import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { I18nProvider } from '@/shared/i18n/I18nProvider'
import { OrderPage } from './OrderPage'
import { OrdersPage } from './OrdersPage'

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
const ASSET = '5b0000aa-0000-4000-8000-0000000000aa'
const summary = (n: number, patch: Record<string, unknown> = {}) => ({
  id: `5b000000-0000-4000-8000-00000000000${n}`,
  number: `OBO-5B00000000004000800000000000000${n}`,
  totalUzs: String(190000 * n),
  currency: 'UZS',
  deliveryMethod: 'STORE',
  status: 'NEW',
  createdAt: `2026-12-1${n}T13:55:08.629Z`,
  origin: 'CUSTOMER',
  ...patch,
})
const detail = (patch: Record<string, unknown> = {}) => ({
  item: {
    ...summary(2, { deliveryMethod: 'DRIVER', totalUzs: '381335' }),
    currentRevision: 1,
    inventoryWorkflow: 'LEGACY',
    fulfillment: {
      deliveryMethod: 'DRIVER',
      contactName: 'Dilnoza',
      contactPhone: '+998935550011',
      carNumber: null,
      deliveryAddress: 'Chorsu, 12',
      deliveryDetails: null,
      note: null,
    },
    items: [
      {
        productId: '5b000000-0000-4000-8000-0000000000a1',
        sku: 'CH-001',
        nameRu: 'Шоколад',
        nameUz: 'Shokolad',
        packType: 'A',
        piecesPerBox: 720,
        blocksPerBox: 12,
        piecesPerBlock: 60,
        unit: 'BOX',
        quantity: 2,
        unitPriceUzs: '190000',
        lineTotalUzs: '380000',
        fulfilledQuantity: 1,
        fulfillmentSource: 'WAREHOUSE',
      },
      {
        productId: '5b000000-0000-4000-8000-0000000000a2',
        sku: 'WF-001',
        nameRu: 'Вафли',
        nameUz: 'Vafli',
        packType: 'B',
        piecesPerBox: 60,
        blocksPerBox: null,
        piecesPerBlock: null,
        unit: 'PIECE',
        quantity: 5,
        unitPriceUzs: '267',
        lineTotalUzs: '1335',
        fulfilledQuantity: 0,
        fulfillmentSource: null,
      },
    ],
    ...patch,
  },
})

type Answer = readonly [status: number, body: unknown]
const refused = (status: number, code: string): Answer => [status, { error: { code } }]

/** Answers by path; `asked` records every path the pages requested. */
function show(path: string, answers: Record<string, Answer>) {
  const asked: string[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof fetch>((input) => {
      asked.push(String(input))
      const [status, body] = answers[String(input)] ?? refused(404, 'NOT_FOUND')
      return Promise.resolve(new Response(JSON.stringify(body), { status }))
    }),
  )
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <I18nProvider>
        <MemoryRouter initialEntries={[path]}>
          <Routes>
            <Route path="/account/orders" element={<OrdersPage />} />
            <Route path="/account/orders/:id" element={<OrderPage />} />
            <Route path="/login" element={<p>login page</p>} />
          </Routes>
        </MemoryRouter>
      </I18nProvider>
    </QueryClientProvider>,
  )
  return asked
}

const list = (items: unknown[], page: number, total: number): Answer => [
  200,
  { items, pagination: { page, limit: 10, total, totalPages: Math.ceil(total / 10) } },
]

afterEach(() => vi.unstubAllGlobals())

describe('OrdersPage', () => {
  it('lists the customer’s orders with a link to each', async () => {
    show('/account/orders', {
      '/api/auth/session': [200, session],
      '/api/account/orders?page=1&limit=10': list(
        [summary(3, { status: 'CONFIRMED' }), summary(1)],
        1,
        2,
      ),
    })

    const rows = await screen.findAllByRole('link', { name: /OBO-/ })
    expect(rows.map((row) => row.getAttribute('href'))).toEqual([
      '/account/orders/5b000000-0000-4000-8000-000000000003',
      '/account/orders/5b000000-0000-4000-8000-000000000001',
    ])
    expect(within(rows[0]!).getByText('13.12.2026, 18:55')).toBeInTheDocument()
    expect(within(rows[0]!).getByText(/570\s000/)).toBeInTheDocument()
    expect(
      within(rows[0]!).getByLabelText('OBO-5B000000000040008000000000000003'),
    ).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: /саҳифа|sahifa|страниц|pages/i })).toBeNull()
  })

  it('moves between pages', async () => {
    const asked = show('/account/orders', {
      '/api/auth/session': [200, session],
      '/api/account/orders?page=1&limit=10': list([summary(3)], 1, 11),
      '/api/account/orders?page=2&limit=10': list([summary(1)], 2, 11),
    })

    fireEvent.click(await screen.findByRole('button', { name: /кейинги|keyingi|следующ|next/i }))

    expect(await screen.findByText('2 / 2')).toBeInTheDocument()
    expect(asked).toContain('/api/account/orders?page=2&limit=10')
    expect(await screen.findByLabelText('OBO-5B000000000040008000000000000001')).toBeInTheDocument()
  })

  it('invites a customer without orders to the catalog', async () => {
    show('/account/orders', {
      '/api/auth/session': [200, session],
      '/api/account/orders?page=1&limit=10': list([], 1, 0),
    })

    expect(await screen.findByRole('link', { name: /каталог|katalog|catalog/i })).toHaveAttribute(
      'href',
      '/catalog',
    )
  })

  it('asks a guest to sign in and requests no orders', async () => {
    const asked = show('/account/orders', { '/api/auth/session': refused(401, 'UNAUTHENTICATED') })

    expect(
      await screen.findByRole('link', { name: /кириш|kirish|войти|sign in/i }),
    ).toHaveAttribute('href', '/login')
    expect(asked).toEqual(['/api/auth/session'])
  })
})

describe('OrderPage', () => {
  const ID = '5b000000-0000-4000-8000-000000000002'
  const path = `/account/orders/${ID}`

  it('shows the order as agreed, and the payment QR while it can be paid that way', async () => {
    show(path, {
      '/api/auth/session': [200, session],
      [`/api/account/orders/${ID}`]: [200, detail()],
      [`/api/account/orders/${ID}/payment-qr`]: [
        200,
        { available: true, asset: { id: ASSET, sha256: 'a'.repeat(64), width: 600, height: 600 } },
      ],
    })

    expect(await screen.findByLabelText('OBO-5B000000000040008000000000000002')).toBeInTheDocument()
    expect(screen.getByText('Dilnoza')).toBeInTheDocument()
    expect(screen.getByText('Chorsu, 12')).toBeInTheDocument()
    expect(screen.getByText(/380\s000/)).toBeInTheDocument()
    expect(screen.getAllByText(/381\s335/)).not.toHaveLength(0)
    expect(screen.getByText(/2 × .* · 190\s000 .* · .*: 1$/)).toBeInTheDocument()
    expect(await screen.findByRole('img')).toHaveAttribute(
      'src',
      `/api/account/orders/${ID}/payment-qr/image/${ASSET}`,
    )
    expect(screen.getByText('PLADIS MAX')).toBeInTheDocument()
  })

  it('shows no QR when the shop’s payment QR is off', async () => {
    show(path, {
      '/api/auth/session': [200, session],
      [`/api/account/orders/${ID}`]: [200, detail()],
      [`/api/account/orders/${ID}/payment-qr`]: [200, { available: false, reason: 'DISABLED' }],
    })

    expect(await screen.findByText('Dilnoza')).toBeInTheDocument()
    expect(screen.queryByRole('img')).not.toBeInTheDocument()
    expect(screen.queryByText('PLADIS MAX')).not.toBeInTheDocument()
  })

  it.each([
    ['cancelled', { status: 'CANCELLED' }],
    ['placed by the shop', { origin: 'ADMIN' }],
  ])('does not even ask for the QR of an order that is %s', async (_, patch) => {
    const asked = show(path, {
      '/api/auth/session': [200, session],
      [`/api/account/orders/${ID}`]: [200, detail(patch)],
    })

    expect(await screen.findByText('Dilnoza')).toBeInTheDocument()
    expect(asked).not.toContain(`/api/account/orders/${ID}/payment-qr`)
  })

  it('says so when the order is not this customer’s', async () => {
    show(path, {
      '/api/auth/session': [200, session],
      [`/api/account/orders/${ID}`]: refused(404, 'NOT_FOUND'),
    })

    expect(await screen.findByText(/топилмади|topilmadi|не найден|not found/i)).toBeInTheDocument()
  })
})
