import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Outlet } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ORDER } from '../../orders/testing'
import { administrator, api, failure, sessionOf, show } from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { account, CUSTOMER, entry, payment } from '../testing'
import { CustomerAccountPage } from './CustomerAccountPage'

const ACCOUNT = `GET /api/admin/finance/customers/${CUSTOMER}`
const PAYMENTS = `${ACCOUNT}/payments`
const paid = (items: unknown[], at = 1, totalPages = 1) => ({
  items,
  pagination: { page: at, limit: 24, total: items.length, totalPages },
})

function open(path = `/admin/finance/${CUSTOMER}`) {
  const workspace: Workspace = { session: sessionOf(administrator) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { path: 'finance', element: <p>the list</p> },
          { path: 'finance/:customerId', element: <CustomerAccountPage /> },
          { path: 'orders/:id', element: <p>the order</p> },
        ],
      },
    ],
    path,
  )
}
const section = (name: string) =>
  screen.getByRole('heading', { name }).closest('section') as HTMLElement
const rowsOf = (name: string) =>
  within(section(name))
    .queryAllByRole('listitem')
    .map((row) => row.textContent)

afterEach(() => vi.unstubAllGlobals())

describe('CustomerAccountPage', () => {
  it('shows what the customer owes and every movement with the debt after it', async () => {
    const calls = api({
      [ACCOUNT]: [
        200,
        account({
          entries: [
            entry({
              id: '0c000000-0000-4000-8000-000000000000',
              kind: 'OPENING',
              amountUzs: '50000',
              balanceAfterUzs: '50000',
              order: null,
              reason: 'Eski daftardan',
            }),
            entry({ balanceAfterUzs: '250000' }),
            entry({
              id: '0c000000-0000-4000-8000-000000000002',
              kind: 'PAYMENT',
              amountUzs: '-30000',
              balanceAfterUzs: '220000',
              order: null,
            }),
            entry({
              id: '0c000000-0000-4000-8000-000000000003',
              kind: 'ADJUSTMENT',
              amountUzs: '-20000',
              balanceAfterUzs: '200000',
              order: null,
              reason: 'Kelishuv',
            }),
          ],
        }),
      ],
      [PAYMENTS]: [200, paid([])],
    })
    open()

    expect(await screen.findByRole('heading', { name: 'Aziz Karimov' })).toBeInTheDocument()
    expect(
      [...section('Qarz').querySelectorAll('dl div')].map((figure) => figure.textContent),
    ).toEqual(['Hozirgi qarz200 000 so‘m', 'Telefon raqam+998901234567'])
    expect(section('Qarz').querySelector('[data-owed]')).toHaveAttribute('data-owed', 'true')
    expect(rowsOf('Hisob harakatlari')).toEqual([
      'Boshlang‘ich qarz+50 000 so‘m16.12.2026, 14:05ownerQarz: 50 000 so‘mEski daftardan',
      'Buyurtma qarzga yozildi+200 000 so‘m16.12.2026, 14:05ownerQarz: 250 000 so‘mBuyurtmani ochish',
      'Qarz to‘lovi−30 000 so‘m16.12.2026, 14:05ownerQarz: 220 000 so‘m',
      'Tuzatish−20 000 so‘m16.12.2026, 14:05ownerQarz: 200 000 so‘mKelishuv',
    ])
    expect(
      within(section('Hisob harakatlari')).getByRole('link', { name: 'Buyurtmani ochish' }),
    ).toHaveAttribute('href', `/admin/orders/${ORDER}`)
    expect(await screen.findByText('Hali to‘lov yo‘q.')).toBeInTheDocument()
    expect(calls.map((call) => call.path).sort()).toEqual([
      `/api/admin/finance/customers/${CUSTOMER}/payments?page=1&limit=24`,
      `/api/admin/finance/customers/${CUSTOMER}?page=1&limit=24`,
    ])
  })

  it('shows the payments received, what a corrected one counts as, and their orders', async () => {
    api({
      [ACCOUNT]: [200, account()],
      [PAYMENTS]: [
        200,
        paid([
          payment(),
          payment({
            id: '0a000000-0000-4000-8000-000000000002',
            orderId: null,
            method: 'CARD',
            amountUzs: '50000',
            effectiveAmountUzs: '45000',
            correctionRevision: 1,
          }),
        ]),
      ],
    })
    open()

    await waitFor(() =>
      expect(rowsOf('To‘lovlar')).toEqual([
        'Naqd100 000 so‘m16.12.2026, 14:00ownerBuyurtmani ochishTo‘g‘rilash',
        'Karta45 000 so‘m16.12.2026, 14:00ownerTuzatilgan, avval 50 000 so‘mTo‘g‘rilash',
      ]),
    )
    expect(
      within(section('To‘lovlar')).getByRole('link', { name: 'Buyurtmani ochish' }),
    ).toHaveAttribute('href', `/admin/orders/${ORDER}`)
  })

  it('says so when the customer owes nothing and nothing has moved', async () => {
    api({
      [ACCOUNT]: [
        200,
        account({
          customer: { id: CUSTOMER, displayName: 'Bobur', phone: null, version: 1 },
          balanceUzs: '0',
          entries: [],
          pagination: { page: 1, limit: 24, total: 0, totalPages: 0 },
        }),
      ],
      [PAYMENTS]: [200, paid([])],
    })
    open()

    expect(await screen.findByText('Hali harakat yo‘q.')).toBeInTheDocument()
    expect(
      [...section('Qarz').querySelectorAll('dl div')].map((figure) => figure.textContent),
    ).toEqual(['Hozirgi qarz0 so‘m'])
    expect(section('Qarz').querySelector('[data-owed]')).toHaveAttribute('data-owed', 'false')
  })

  it('pages the movements and the payments each on their own', async () => {
    const calls = api({
      [ACCOUNT]: [200, account({ pagination: { page: 2, limit: 24, total: 60, totalPages: 3 } })],
      [PAYMENTS]: [200, paid([payment()], 1, 2)],
    })
    const router = open(`/admin/finance/${CUSTOMER}?page=2`)

    const movements = await screen.findByRole('navigation', { name: 'Harakatlar sahifalari' })
    const payments = await screen.findByRole('navigation', { name: 'To‘lovlar sahifalari' })
    expect(movements).toHaveTextContent('2 / 3')
    expect(payments).toHaveTextContent('1 / 2')
    expect(within(payments).getByRole('button', { name: 'Oldingi' })).toBeDisabled()
    fireEvent.click(within(payments).getByRole('button', { name: 'Keyingi' }))

    await waitFor(() => expect(router.state.location.search).toBe('?page=2&payments=2'))
    fireEvent.click(
      within(screen.getByRole('navigation', { name: 'Harakatlar sahifalari' })).getByRole(
        'button',
        { name: 'Oldingi' },
      ),
    )

    await waitFor(() => expect(router.state.location.search).toBe('?payments=2'))
    await waitFor(() => expect(calls).toHaveLength(4))
    expect(calls.map((call) => call.path)).toEqual(
      expect.arrayContaining([
        `/api/admin/finance/customers/${CUSTOMER}?page=2&limit=24`,
        `/api/admin/finance/customers/${CUSTOMER}/payments?page=1&limit=24`,
        `/api/admin/finance/customers/${CUSTOMER}/payments?page=2&limit=24`,
        `/api/admin/finance/customers/${CUSTOMER}?page=1&limit=24`,
      ]),
    )
  })

  it.each([[failure(404, 'NOT_FOUND')], [failure(400, 'INVALID_REQUEST')]])(
    'says so when there is no such customer',
    async (answer) => {
      api({ [ACCOUNT]: answer, [PAYMENTS]: answer })
      open()

      expect(await screen.findByText('Bunday yozuv topilmadi.')).toBeInTheDocument()
      expect(screen.getByRole('heading', { level: 1, name: 'Mijoz hisobi' })).toBeInTheDocument()
      expect(screen.queryByRole('heading', { name: 'Qarz' })).toBeNull()
    },
  )

  it.each([
    [failure(403, 'FORBIDDEN'), 'Bu bo‘lim faqat administrator uchun.'],
    [failure(500, 'FINANCE_INTEGRITY'), 'Bu hisob yozuvlarini administrator tekshirishi kerak.'],
  ])('says why the account was refused', async (answer, text) => {
    api({ [ACCOUNT]: answer, [PAYMENTS]: [200, paid([])] })
    open()

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(screen.queryByRole('heading', { name: 'Qarz' })).toBeNull()
  })

  it('offers to try again when the account could not be reached', async () => {
    api({
      [ACCOUNT]: [
        [0, null],
        [200, account()],
      ],
      [PAYMENTS]: [200, paid([])],
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Qayta urinish' }))

    expect(await screen.findByRole('heading', { name: 'Aziz Karimov' })).toBeInTheDocument()
  })

  it('shows the account though the payments could not be read, and reads them again when asked', async () => {
    api({
      [ACCOUNT]: [200, account()],
      [PAYMENTS]: [failure(500, 'INTERNAL_ERROR'), [200, paid([payment()])]],
    })
    open()

    expect(await screen.findByText('Amal bajarilmadi. Qayta urinib ko‘ring.')).toBeInTheDocument()
    expect(rowsOf('Hisob harakatlari')).toHaveLength(1)
    fireEvent.click(within(section('To‘lovlar')).getByRole('button', { name: 'Qayta urinish' }))

    await waitFor(() => expect(rowsOf('To‘lovlar')).toHaveLength(1))
    expect(screen.queryByText('Amal bajarilmadi. Qayta urinib ko‘ring.')).toBeNull()
  })

  it('leads back to the list of customers', async () => {
    api({ [ACCOUNT]: [200, account()], [PAYMENTS]: [200, paid([])] })
    open()

    await screen.findByRole('heading', { name: 'Aziz Karimov' })
    expect(screen.getByRole('link', { name: 'Moliya' })).toHaveAttribute('href', '/admin/finance')
  })
})
