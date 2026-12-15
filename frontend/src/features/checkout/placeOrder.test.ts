import { afterEach, describe, expect, it, vi } from 'vitest'
import type { CheckoutContext, Quote } from '@/features/cart/model'
import type { Attempt } from './api'
import { placeOrder, retryAttempt } from './placeOrder'

const lines = [
  { productId: '5b000000-0000-4000-8000-000000000001', unit: 'BOX' as const, quantity: 2 },
]
const fulfillment = {
  deliveryMethod: 'STORE' as const,
  contactName: 'Aziz',
  contactPhone: null,
  carNumber: null,
  deliveryAddress: null,
  deliveryDetails: null,
  note: null,
}
const quote = (patch: Partial<Quote> = {}, lineTotalUzs = '380000'): Quote => ({
  items: [
    {
      ...lines[0]!,
      status: 'AVAILABLE',
      sku: 'CH-001',
      nameRu: 'Шоколад',
      nameUz: 'Shokolad',
      packType: 'A',
      piecesPerBox: 720,
      blocksPerBox: 12,
      piecesPerBlock: 60,
      unitPriceUzs: '190000',
      lineTotalUzs,
    },
  ],
  currency: 'UZS',
  totalUzs: lineTotalUzs,
  canSubmit: true,
  quoteToken: 'q'.repeat(43),
  expiresAt: '2026-12-15T14:10:00.000Z',
  ...patch,
})
const order = {
  id: '5b000000-0000-4000-8000-0000000000aa',
  number: 'OBO-5B0000000000400080000000000000AA',
  currency: 'UZS',
  totalUzs: '380000',
  deliveryMethod: 'STORE',
  status: 'NEW',
  createdAt: '2026-12-15T13:55:08.629Z',
  publicToken: 'p'.repeat(43),
}
const KEY = '0f0e0d0c-0b0a-4908-8706-050403020100'
const context = (csrfToken = 'a'.repeat(43)) => {
  const value: CheckoutContext = {
    audience: 'GUEST',
    csrfToken,
    expiresAt: '2026-12-16T12:00:00.000Z',
  }
  return { current: () => Promise.resolve(value), renewed: () => Promise.resolve(value) }
}
const error = (status: number, code: string) =>
  new Response(JSON.stringify({ error: { code, message: '', requestId: '' } }), { status })
const ok = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status })

function answers(...responses: Array<Response | Error>) {
  const fetchMock = vi.fn<typeof fetch>()
  for (const response of responses) {
    if (response instanceof Error) fetchMock.mockRejectedValueOnce(response)
    else fetchMock.mockResolvedValueOnce(response)
  }
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

function place(
  shown: Quote = quote({ canSubmit: false, quoteToken: null, expiresAt: null }),
  payFirst = false,
) {
  const remembered: Array<Attempt | null> = []
  const outcome = placeOrder({
    lines,
    fulfillment,
    shown,
    payFirst,
    context: context(),
    remember: (attempt) => remembered.push(attempt),
    newRequestKey: () => KEY,
  })
  return { outcome, remembered }
}

afterEach(() => vi.unstubAllGlobals())

describe('placeOrder', () => {
  it('quotes the cart with the fulfillment details and submits that quote', async () => {
    const fetchMock = answers(ok(quote()), ok({ outcome: 'ORDER', order }, 201))

    const { outcome, remembered } = place()

    await expect(outcome).resolves.toEqual({ kind: 'placed', order })
    expect(fetchMock.mock.calls.map(([path]) => path)).toEqual(['/api/orders/quote', '/api/orders'])
    expect(JSON.parse(String(fetchMock.mock.calls[0]?.[1]?.body))).toEqual({
      items: lines,
      fulfillment,
    })
    expect(JSON.parse(String(fetchMock.mock.calls[1]?.[1]?.body))).toEqual({
      quoteToken: 'q'.repeat(43),
      requestKey: KEY,
    })
    expect(fetchMock.mock.calls[1]?.[1]?.headers).toMatchObject({ 'x-csrf-token': 'a'.repeat(43) })
    expect(remembered).toEqual([{ quoteToken: 'q'.repeat(43), requestKey: KEY }, null])
  })

  it('submits nothing when the offer is not the one on the buyer’s screen', async () => {
    const fetchMock = answers(ok(quote({}, '420000')))

    const { outcome, remembered } = place()

    await expect(outcome).resolves.toMatchObject({
      kind: 'changed',
      quote: { totalUzs: '420000' },
    })
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(remembered).toEqual([])
  })

  it('sends the buyer back to the cart when a line cannot be bought', async () => {
    answers(ok(quote({ canSubmit: false, quoteToken: null, expiresAt: null })))

    await expect(place().outcome).resolves.toMatchObject({ kind: 'cart' })
  })

  it('shows the fresh quote when prices changed between quoting and submitting', async () => {
    answers(ok(quote()), ok({ outcome: 'REQUOTE', quote: quote({}, '420000') }))

    const { outcome, remembered } = place()

    await expect(outcome).resolves.toMatchObject({
      kind: 'changed',
      quote: { totalUzs: '420000' },
    })
    expect(remembered.at(-1)).toBeNull()
  })

  it('insists on the payment step for a customer who was told they pay first', async () => {
    const fetchMock = answers(ok(quote()), ok({ outcome: 'PAYMENT', id: order.id }, 201))

    const { outcome, remembered } = place(undefined, true)

    await expect(outcome).resolves.toEqual({ kind: 'payment', id: order.id })
    const attempt = { quoteToken: 'q'.repeat(43), requestKey: KEY, requirePaymentQr: true }
    expect(JSON.parse(String(fetchMock.mock.calls[1]?.[1]?.body))).toEqual(attempt)
    expect(remembered).toEqual([attempt, null])
  })

  it('orders nothing when the shop switched the payment QR off in the meantime', async () => {
    answers(ok(quote()), error(409, 'PAYMENT_QR_UNAVAILABLE'))

    await expect(place(undefined, true).outcome).resolves.toEqual({
      kind: 'refused',
      reason: 'qr',
    })
  })

  it.each([
    ['no answer at all', new TypeError('Failed to fetch')],
    ['a server failure', error(500, 'INTERNAL_ERROR')],
    ['a gateway page instead of JSON', new Response('<html>', { status: 502 })],
    ['“busy, retry the same request”', error(409, 'ORDER_BUSY')],
    ['an answer that cannot be read', ok({ outcome: 'ORDER' }, 201)],
  ])('keeps the attempt after %s, because the order may exist', async (_, response) => {
    answers(ok(quote()), response)

    const { outcome, remembered } = place()

    await expect(outcome).resolves.toEqual({
      kind: 'unknown',
      attempt: { quoteToken: 'q'.repeat(43), requestKey: KEY },
    })
    expect(remembered).toEqual([{ quoteToken: 'q'.repeat(43), requestKey: KEY }])
  })

  it.each([
    ['QUOTE_EXPIRED', 409, 'expired'],
    ['NOT_FOUND', 404, 'expired'],
    ['CSRF_INVALID', 403, 'expired'],
    ['RATE_LIMITED', 429, 'busy'],
    ['QUOTE_USED', 409, 'failed'],
  ])('forgets the attempt when the API refuses with %s', async (code, status, reason) => {
    answers(ok(quote()), error(status, code))

    const { outcome, remembered } = place()

    await expect(outcome).resolves.toEqual({ kind: 'refused', reason })
    expect(remembered.at(-1)).toBeNull()
  })

  it('points at the phone number when the API cannot read it', async () => {
    answers(error(400, 'INVALID_PHONE'))

    await expect(place().outcome).resolves.toEqual({ kind: 'refused', reason: 'phone' })
  })

  it('treats a failed quote as nothing sent', async () => {
    answers(new TypeError('Failed to fetch'))

    const { outcome, remembered } = place()

    await expect(outcome).resolves.toEqual({ kind: 'refused', reason: 'failed' })
    expect(remembered).toEqual([])
  })
})

describe('retryAttempt', () => {
  it('sends the very same attempt again', async () => {
    const fetchMock = answers(ok({ outcome: 'ORDER', order }))
    const attempt = { quoteToken: 'q'.repeat(43), requestKey: KEY }
    const remembered: Array<Attempt | null> = []

    const outcome = await retryAttempt(attempt, context('b'.repeat(43)), (next) =>
      remembered.push(next),
    )

    expect(outcome).toEqual({ kind: 'placed', order })
    expect(JSON.parse(String(fetchMock.mock.calls[0]?.[1]?.body))).toEqual(attempt)
    expect(fetchMock.mock.calls[0]?.[1]?.headers).toMatchObject({ 'x-csrf-token': 'b'.repeat(43) })
    expect(remembered).toEqual([null])
  })

  it('keeps the attempt while the result is still unknown', async () => {
    answers(new TypeError('Failed to fetch'))
    const attempt = { quoteToken: 'q'.repeat(43), requestKey: KEY }

    await expect(retryAttempt(attempt, context(), () => undefined)).resolves.toEqual({
      kind: 'unknown',
      attempt,
    })
  })
})
