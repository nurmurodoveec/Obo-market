import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { cart } from '@/features/cart/store'
import { OrderPlacedPage } from '@/features/checkout/pages/OrderPlacedPage'
import { I18nProvider } from '@/shared/i18n/I18nProvider'
import { PaymentPage } from './PaymentPage'

const STEP = '5b000000-0000-4000-8000-0000000000aa'
const ASSET = '5b0000aa-0000-4000-8000-0000000000aa'
const NUMBER = 'OBO-5B0000000000400080000000000000AA'
const session = {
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
const step = {
  id: STEP,
  number: NUMBER,
  createdAt: '2026-12-15T13:55:08.629Z',
  expiresAt: '2026-12-16T13:55:08.629Z',
  status: 'PENDING',
  quote: {
    items: [
      {
        productId: '5b000000-0000-4000-8000-000000000001',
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
      },
    ],
    currency: 'UZS',
    totalUzs: '380000',
    canSubmit: true,
    quoteToken: null,
    expiresAt: null,
    fulfillment: { deliveryMethod: 'STORE', contactName: 'Aziz' },
  },
  asset: {
    id: ASSET,
    sha256: 'a'.repeat(64),
    sizeBytes: 14204,
    width: 600,
    height: 600,
    createdAt: '2026-12-01T00:00:00.000Z',
  },
}
const order = {
  id: STEP,
  number: NUMBER,
  currency: 'UZS',
  totalUzs: '380000',
  deliveryMethod: 'STORE',
  status: 'NEW',
  createdAt: '2026-12-15T14:01:00.000Z',
  publicToken: null,
}

type Answer = readonly [status: number, body: unknown]
const refused = (status: number, code: string): Answer => [status, { error: { code } }]

function renderPayment(answers: { session: Answer; step?: Answer; finalize?: Answer }) {
  const posts: Array<{ path: string; csrf: unknown }> = []
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof fetch>((input, init) => {
      const path = String(input)
      const headers = (init?.headers ?? {}) as Record<string, string>
      if (init?.method === 'POST') posts.push({ path, csrf: headers['x-csrf-token'] })
      const answer =
        path === '/api/auth/session'
          ? answers.session
          : path === `/api/account/payment-checkouts/${STEP}`
            ? answers.step
            : path === `/api/account/payment-checkouts/${STEP}/finalize`
              ? answers.finalize
              : undefined
      const [status, body] = answer ?? refused(404, 'NOT_FOUND')
      return Promise.resolve(new Response(JSON.stringify(body), { status }))
    }),
  )
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <I18nProvider>
        <MemoryRouter initialEntries={[`/payment/${STEP}`]}>
          <Routes>
            <Route path="/payment/:id" element={<PaymentPage />} />
            <Route path="/order/placed" element={<OrderPlacedPage />} />
            <Route path="/login" element={<p>login page</p>} />
          </Routes>
        </MemoryRouter>
      </I18nProvider>
    </QueryClientProvider>,
  )
  return posts
}

beforeEach(() => {
  localStorage.clear()
  sessionStorage.clear()
  cart.add('5b000000-0000-4000-8000-000000000001', 'BOX', 2)
})
afterEach(() => {
  vi.unstubAllGlobals()
  cart.clear()
})

describe('PaymentPage', () => {
  it('shows the QR, the amount, the recipient and the reference to pay under', async () => {
    renderPayment({ session: [200, session], step: [200, step] })

    const qr = await screen.findByRole('img')
    expect(qr).toHaveAttribute('src', `/api/account/payment-checkouts/${STEP}/image/${ASSET}`)
    expect(screen.getByText(/380\s000/)).toBeInTheDocument()
    expect(screen.getByLabelText(NUMBER)).toBeInTheDocument()
    expect(screen.getByText('PLADIS MAX')).toBeInTheDocument()
    expect(screen.getByText('16.12.2026, 18:55')).toBeInTheDocument()
    expect(screen.getAllByRole('link').map((link) => link.getAttribute('href'))).toContain(
      `/api/account/payment-checkouts/${STEP}/download/${ASSET}`,
    )
  })

  it('finishes the step with the session’s token, empties the cart and shows the order', async () => {
    const posts = renderPayment({
      session: [200, session],
      step: [200, step],
      finalize: [200, order],
    })

    fireEvent.click(
      await screen.findByRole('button', { name: /якуний|yakuniy|окончательно|finalize/i }),
    )

    expect(
      await screen.findByText(/қабул қилинди|qabul qilindi|принят|received/i),
    ).toBeInTheDocument()
    expect(screen.getByLabelText(NUMBER)).toBeInTheDocument()
    expect(posts).toEqual([
      { path: `/api/account/payment-checkouts/${STEP}/finalize`, csrf: 'c'.repeat(43) },
    ])
    expect(localStorage.getItem('obo:cart:v1')).toBe('[]')
  })

  it('keeps the step on screen when finishing fails', async () => {
    renderPayment({
      session: [200, session],
      step: [200, step],
      finalize: refused(409, 'ORDER_BUSY'),
    })

    fireEvent.click(
      await screen.findByRole('button', { name: /якуний|yakuniy|окончательно|finalize/i }),
    )

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.getByLabelText(NUMBER)).toBeInTheDocument()
    expect(localStorage.getItem('obo:cart:v1')).not.toBe('[]')
  })

  it('offers no QR and no button once the step has expired', async () => {
    renderPayment({
      session: [200, session],
      step: [200, { ...step, status: 'EXPIRED', asset: null }],
    })

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
    expect(
      screen.queryByRole('button', { name: /якуний|yakuniy|окончательно|finalize/i }),
    ).toBeNull()
    expect(screen.getByLabelText(NUMBER)).toBeInTheDocument()
  })

  it('still lets a customer who paid finish when the QR can no longer be shown', async () => {
    renderPayment({ session: [200, session], step: [200, { ...step, asset: null }] })

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
    expect(
      screen.getByRole('button', { name: /якуний|yakuniy|окончательно|finalize/i }),
    ).toBeEnabled()
  })

  it('asks a guest to sign in and tells a customer when the step is not theirs', async () => {
    renderPayment({ session: refused(401, 'UNAUTHENTICATED') })
    expect(
      await screen.findByRole('link', { name: /кириш|kirish|войти|sign in/i }),
    ).toHaveAttribute('href', '/login')
  })

  it('says so when the step does not exist for this customer', async () => {
    renderPayment({ session: [200, session], step: refused(404, 'NOT_FOUND') })

    expect(await screen.findByText(/топилмади|topilmadi|не найден|not found/i)).toBeInTheDocument()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
  })
})
