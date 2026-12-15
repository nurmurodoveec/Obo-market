import { afterEach, describe, expect, it, vi } from 'vitest'
import { quoteCart } from './api'
import type { CheckoutContext } from './model'

const lines = [
  { productId: '5b000000-0000-4000-8000-000000000001', unit: 'BOX' as const, quantity: 2 },
]
const quote = {
  items: [
    {
      ...lines[0],
      status: 'AVAILABLE',
      sku: 'CH-001',
      nameRu: 'Шоколад',
      nameUz: 'Shokolad',
      packType: 'A',
      piecesPerBox: 720,
      blocksPerBox: 12,
      piecesPerBlock: 60,
      unitPriceUzs: '190000',
      lineTotalUzs: '380000',
    },
  ],
  currency: 'UZS',
  totalUzs: '380000',
  canSubmit: false,
  quoteToken: null,
  expiresAt: null,
  fulfillment: null,
}
const context = (csrfToken: string): CheckoutContext => ({
  audience: 'GUEST',
  csrfToken,
  expiresAt: '2026-12-16T12:00:00.000Z',
})

afterEach(() => vi.unstubAllGlobals())

describe('quoteCart', () => {
  it('sends the cart with the context token and returns the priced cart', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(new Response(JSON.stringify(quote), { status: 200 }))
    vi.stubGlobal('fetch', fetchMock)
    const renewed = vi.fn()

    const result = await quoteCart(lines, {
      current: () => Promise.resolve(context('a'.repeat(43))),
      renewed,
    })

    expect(result.totalUzs).toBe('380000')
    const request = fetchMock.mock.calls[0]?.[1]
    expect(request?.headers).toMatchObject({ 'x-csrf-token': 'a'.repeat(43) })
    expect(JSON.parse(String(request?.body))).toEqual({ items: lines })
    expect(renewed).not.toHaveBeenCalled()
  })

  it.each(['CHECKOUT_CONTEXT_REQUIRED', 'CSRF_INVALID'])(
    'asks once more with a fresh context after %s',
    async (code) => {
      const fetchMock = vi
        .fn<typeof fetch>()
        .mockResolvedValueOnce(
          new Response(JSON.stringify({ error: { code, message: '', requestId: '' } }), {
            status: 403,
          }),
        )
        .mockResolvedValueOnce(new Response(JSON.stringify(quote), { status: 200 }))
      vi.stubGlobal('fetch', fetchMock)

      const result = await quoteCart(lines, {
        current: () => Promise.resolve(context('a'.repeat(43))),
        renewed: () => Promise.resolve(context('b'.repeat(43))),
      })

      expect(result.totalUzs).toBe('380000')
      expect(fetchMock.mock.calls[1]?.[1]?.headers).toMatchObject({
        'x-csrf-token': 'b'.repeat(43),
      })
    },
  )

  it('does not retry other failures', async () => {
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValueOnce(
      new Response(
        JSON.stringify({ error: { code: 'RATE_LIMITED', message: '', requestId: '' } }),
        {
          status: 429,
        },
      ),
    )
    vi.stubGlobal('fetch', fetchMock)

    await expect(
      quoteCart(lines, {
        current: () => Promise.resolve(context('a'.repeat(43))),
        renewed: () => Promise.resolve(context('b'.repeat(43))),
      }),
    ).rejects.toMatchObject({ code: 'RATE_LIMITED' })
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })
})
