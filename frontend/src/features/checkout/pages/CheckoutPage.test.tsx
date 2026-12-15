import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes, useParams } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { cart } from '@/features/cart/store'
import { I18nProvider } from '@/shared/i18n/I18nProvider'
import { CheckoutPage } from './CheckoutPage'
import { OrderPlacedPage } from './OrderPlacedPage'

const PRODUCT = '5b000000-0000-4000-8000-000000000001'
const item = {
  productId: PRODUCT,
  unit: 'BOX',
  quantity: 2,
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
}
const shopping = {
  items: [item],
  currency: 'UZS',
  totalUzs: '380000',
  canSubmit: false,
  quoteToken: null,
  expiresAt: null,
  fulfillment: null,
}
const order = {
  id: '5b000000-0000-4000-8000-0000000000aa',
  number: 'OBO-5B0000000000400080000000000000AA',
  currency: 'UZS',
  totalUzs: '380000',
  deliveryMethod: 'PARKING',
  status: 'NEW',
  createdAt: '2026-12-15T13:55:08.629Z',
  publicToken: 'p'.repeat(43),
}

const customer = {
  user: {
    id: '5c000000-0000-4000-8000-000000000001',
    role: 'CUSTOMER',
    login: null,
    phone: '+998901234567',
    enabled: true,
    mustChangePassword: false,
    employeeId: null,
    customerId: '3d8c88ec-d781-46d5-9f2b-bf171ea1a14e',
    displayName: 'Aziz Karimov',
    wholesaleApproved: false,
  },
  csrfToken: 'c'.repeat(43),
  expiresAt: '2026-12-15T20:28:23.706Z',
}
const STEP = '5b000000-0000-4000-8000-0000000000bb'

/**
 * Answers like the API; `sent` collects the bodies of the changes the page requested.
 *
 * @param payment for a signed-in customer: their open payment step and whether they pay first
 */
function api(submitAnswer: () => Response, payment?: { id: string | null; qrEnabled: boolean }) {
  const sent: Array<{ path: string; body: Record<string, unknown> }> = []
  const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status })
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof fetch>((input, init) => {
      const path = String(input)
      const body = init?.body ? (JSON.parse(String(init.body)) as Record<string, unknown>) : {}
      if (init?.method === 'POST') sent.push({ path, body })
      if (path === '/api/auth/session') {
        return Promise.resolve(
          payment ? json(customer) : json({ error: { code: 'UNAUTHENTICATED' } }, 401),
        )
      }
      if (path === '/api/account/payment-checkouts' && payment) {
        return Promise.resolve(json(payment))
      }
      if (path === '/api/orders/context') {
        return Promise.resolve(
          json({
            audience: 'GUEST',
            csrfToken: 'a'.repeat(43),
            expiresAt: '2026-12-16T12:00:00.000Z',
          }),
        )
      }
      if (path === '/api/orders/quote') {
        return Promise.resolve(
          json(
            body.fulfillment
              ? {
                  ...shopping,
                  canSubmit: true,
                  quoteToken: 'q'.repeat(43),
                  expiresAt: '2026-12-15T14:10:00.000Z',
                  fulfillment: body.fulfillment,
                }
              : shopping,
          ),
        )
      }
      if (path === '/api/orders') return Promise.resolve(submitAnswer())
      if (path === '/api/orders/public') {
        return Promise.resolve(json({ ...order, id: undefined, publicToken: undefined }))
      }
      return Promise.resolve(json({ error: { code: 'NOT_FOUND' } }, 404))
    }),
  )
  return sent
}

function renderCheckout() {
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <I18nProvider>
        <MemoryRouter initialEntries={['/checkout']}>
          <Routes>
            <Route path="/checkout" element={<CheckoutPage />} />
            <Route path="/order/placed" element={<OrderPlacedPage />} />
            <Route path="/catalog" element={<p>catalog page</p>} />
            <Route path="/payment/:id" element={<PaymentStub />} />
          </Routes>
        </MemoryRouter>
      </I18nProvider>
    </QueryClientProvider>,
  )
}

function PaymentStub() {
  return <p>payment step {useParams().id}</p>
}

const submitButton = () =>
  screen.findByRole('button', { name: /юбориш|yuborish|отправить|submit/i })
const type = (label: RegExp, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } })

beforeEach(() => {
  localStorage.clear()
  sessionStorage.clear()
  cart.clear()
  cart.add(PRODUCT, 'BOX', 2)
})
afterEach(() => {
  vi.unstubAllGlobals()
  cart.clear()
})

describe('CheckoutPage', () => {
  it('asks for what the chosen delivery method needs before sending anything', async () => {
    const sent = api(() => new Response('{}', { status: 500 }))
    renderCheckout()
    const button = await submitButton()
    await waitFor(() => expect(button).toBeEnabled())

    fireEvent.click(
      screen.getByRole('radio', { name: /автотураргоҳ|avtoturargoh|парковк|parking/i }),
    )
    type(/исми|ismi|имя|name/i, 'Aziz')
    fireEvent.click(button)

    expect(await screen.findAllByText(/киритинг|kiriting|укажите|enter/i)).not.toHaveLength(0)
    expect(screen.getByLabelText(/телефон|telefon|phone/i)).toHaveAttribute('aria-invalid', 'true')
    expect(sent.filter(({ body }) => body.fulfillment)).toEqual([])
  })

  it('places the order, empties the cart and shows the order number', async () => {
    const sent = api(
      () => new Response(JSON.stringify({ outcome: 'ORDER', order }), { status: 201 }),
    )
    renderCheckout()
    const button = await submitButton()
    await waitFor(() => expect(button).toBeEnabled())

    fireEvent.click(
      screen.getByRole('radio', { name: /автотураргоҳ|avtoturargoh|парковк|parking/i }),
    )
    type(/исми|ismi|имя|name/i, ' Aziz ')
    type(/телефон|telefon|phone/i, '90 123 45 67')
    type(/автомобил|avtomobil|vehicle/i, '01 A 123 BC')
    fireEvent.click(button)

    expect(await screen.findByLabelText(order.number)).toBeInTheDocument()
    expect(screen.getByText(/380\s000/)).toBeInTheDocument()
    const quoted = sent.find(({ body }) => body.fulfillment)
    expect(quoted?.body.fulfillment).toEqual({
      deliveryMethod: 'PARKING',
      contactName: 'Aziz',
      contactPhone: '90 123 45 67',
      carNumber: '01 A 123 BC',
      deliveryAddress: null,
      deliveryDetails: null,
      note: null,
    })
    const submitted = sent.find(({ path }) => path === '/api/orders')
    expect(submitted?.body).toMatchObject({ quoteToken: 'q'.repeat(43) })
    expect(submitted?.body.requestKey).toMatch(/^[0-9a-f-]{36}$/)
    expect(localStorage.getItem('obo:cart:v1')).not.toContain(PRODUCT)
    expect(sessionStorage.getItem('obo:checkout-attempt:v1')).toBeNull()
    expect(JSON.stringify({ ...sessionStorage })).not.toContain('Aziz')
  })

  it('locks the form and offers the same request again when no answer arrives', async () => {
    let answer = (): Response => {
      throw new TypeError('Failed to fetch')
    }
    const sent = api(() => answer())
    renderCheckout()
    const button = await submitButton()
    await waitFor(() => expect(button).toBeEnabled())
    type(/исми|ismi|имя|name/i, 'Aziz')
    fireEvent.click(button)

    const retry = await screen.findByRole('button', {
      name: /текшириш|tekshirish|проверить|check/i,
    })
    expect(screen.getByLabelText(/исми|ismi|имя|name/i)).toBeDisabled()
    expect(screen.getByRole('alert')).toBeInTheDocument()

    answer = () => new Response(JSON.stringify({ outcome: 'ORDER', order }), { status: 200 })
    fireEvent.click(retry)

    expect(await screen.findByLabelText(order.number)).toBeInTheDocument()
    const attempts = sent.filter(({ path }) => path === '/api/orders').map(({ body }) => body)
    expect(attempts).toHaveLength(2)
    expect(attempts[1]).toEqual(attempts[0])
  })

  it('sends a customer who pays first to the payment step, never to an order without it', async () => {
    const sent = api(
      () => new Response(JSON.stringify({ outcome: 'PAYMENT', id: STEP }), { status: 201 }),
      { id: null, qrEnabled: true },
    )
    renderCheckout()
    const button = await screen.findByRole('button', {
      name: /тасдиқлаш|tasdiqlash|подтвердить|confirm/i,
    })
    await waitFor(() => expect(button).toBeEnabled())
    expect(screen.getByLabelText(/исми|ismi|имя|name/i)).toHaveValue('Aziz Karimov')

    fireEvent.click(button)

    expect(await screen.findByText(`payment step ${STEP}`)).toBeInTheDocument()
    expect(sent.find(({ path }) => path === '/api/orders')?.body).toMatchObject({
      requirePaymentQr: true,
    })
    expect(localStorage.getItem('obo:cart:v1')).toContain(PRODUCT)
  })

  it('takes a customer with an open payment step straight back to it', async () => {
    api(() => new Response('{}', { status: 500 }), { id: STEP, qrEnabled: true })
    renderCheckout()

    expect(await screen.findByText(`payment step ${STEP}`)).toBeInTheDocument()
  })
})
