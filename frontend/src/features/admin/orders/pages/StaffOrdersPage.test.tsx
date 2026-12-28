import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Outlet, useLocation } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  administrator,
  api,
  employee,
  failure,
  pageOf,
  sessionOf,
  show,
} from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { NUMBER, ORDER, summary } from '../testing'
import { StaffOrdersPage } from './StaffOrdersPage'

const LIST = 'GET /api/admin/orders'
const OVERVIEW = 'GET /api/admin/overview'
const counts = { newOrders: 3, confirmedOrders: 1, preparingOrders: 0, readyOrders: 2 }
const extra = { completedOrders: 9, customersWithDebt: 1, totalPermanentDebtUzs: '0' }

function Elsewhere() {
  const { pathname, state } = useLocation()
  return (
    <p>
      at {pathname} {JSON.stringify(state)}
    </p>
  )
}

function open(path = '/admin/orders', signedIn = administrator) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { path: 'orders', element: <StaffOrdersPage /> },
          { path: 'orders/:id', element: <Elsewhere /> },
        ],
      },
    ],
    path,
  )
}
const asked = (calls: { method: string; path: string }[]) =>
  calls.filter((call) => call.path.startsWith('/api/admin/orders')).map((call) => call.path)

afterEach(() => vi.unstubAllGlobals())

describe('StaffOrdersPage', () => {
  it('lists the orders with who, how much, where they are and what is still owed', async () => {
    const calls = api({
      [LIST]: [
        200,
        pageOf([
          summary({ paidUzs: '100000', remainingUzs: '200000' }),
          summary({
            id: '0d000000-0000-4000-8000-000000000002',
            number: 'OBO-FFFFFFFFFFFFFFFFFFFFFFFF00000002',
            customer: null,
            contactName: 'Mehmon Vali',
            status: 'READY',
            deliveryMethod: 'DRIVER',
            totalUzs: '1250000',
            paidUzs: '1250000',
            remainingUzs: '0',
          }),
        ]),
      ],
      [OVERVIEW]: [200, { item: { ...counts, ...extra } }],
    })
    open()

    const first = await screen.findByRole('link', { name: /Aziz Karimov/ })
    expect(first).toHaveAttribute('href', `/admin/orders/${ORDER}`)
    expect(first).toHaveTextContent('300 000 so‘m')
    expect(first).toHaveTextContent('Yangi')
    expect(first).toHaveTextContent('15.12.2026, 19:06')
    expect(first).toHaveTextContent('Do‘kondan olib ketish')
    expect(first).toHaveTextContent('Qoldi: 200 000 so‘m')
    expect(within(first).getByLabelText(NUMBER)).toHaveTextContent('…89ABCDEF')
    // A guest is known by the name left with the order; nothing owed is not said.
    const second = screen.getByRole('link', { name: /Mehmon Vali/ })
    expect(second).toHaveTextContent('Tayyor')
    expect(second).toHaveTextContent('Haydovchi orqali yetkazish')
    expect(second).not.toHaveTextContent('Qoldi')
    expect(screen.getByText('Buyurtmalar: 2')).toBeInTheDocument()
    expect(asked(calls)).toEqual(['/api/admin/orders?page=1&limit=24'])
  })

  it('asks for what the address bar says, and nothing the API would refuse', async () => {
    const calls = api({ [LIST]: [200, pageOf([])], [OVERVIEW]: [200, { item: counts }] })
    open('/admin/orders?status=READY&sort=total_desc&q=%20Aziz%20&page=3')

    expect(await screen.findByText('Bunday buyurtma topilmadi.')).toBeInTheDocument()
    expect(asked(calls)).toEqual([
      '/api/admin/orders?page=3&limit=24&status=READY&sort=total_desc&search=Aziz',
    ])
    expect(screen.getByLabelText('Holati')).toHaveValue('READY')
    expect(screen.getByLabelText('Tartib')).toHaveValue('total_desc')
    expect(screen.getByRole('searchbox')).toHaveValue('Aziz')
  })

  it('drops a status, a sort and a page that mean nothing', async () => {
    const calls = api({ [LIST]: [200, pageOf([])], [OVERVIEW]: [200, { item: counts }] })
    open('/admin/orders?status=LOST&sort=random&page=-2')

    await screen.findByText('Bunday buyurtma topilmadi.')
    expect(asked(calls)).toEqual(['/api/admin/orders?page=1&limit=24'])
  })

  it('narrows by status, sort and search, each from the first page', async () => {
    const calls = api({
      [LIST]: [200, pageOf([summary()], 60)],
      [OVERVIEW]: [200, { item: counts }],
    })
    const router = open('/admin/orders?page=2')
    await screen.findByRole('link', { name: /Aziz Karimov/ })

    fireEvent.change(screen.getByLabelText('Holati'), { target: { value: 'CONFIRMED' } })
    await waitFor(() => expect(router.state.location.search).toBe('?status=CONFIRMED'))
    fireEvent.change(screen.getByLabelText('Tartib'), { target: { value: 'total_asc' } })
    await waitFor(() =>
      expect(router.state.location.search).toBe('?status=CONFIRMED&sort=total_asc'),
    )
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: ' 9989 ' } })
    fireEvent.click(screen.getByRole('button', { name: 'Qidirish' }))
    await waitFor(() =>
      expect(router.state.location.search).toBe('?status=CONFIRMED&sort=total_asc&q=9989'),
    )
    await waitFor(() =>
      expect(asked(calls).at(-1)).toBe(
        '/api/admin/orders?page=1&limit=24&status=CONFIRMED&sort=total_asc&search=9989',
      ),
    )
    fireEvent.change(screen.getByLabelText('Holati'), { target: { value: 'all' } })
    await waitFor(() => expect(router.state.location.search).toBe('?sort=total_asc&q=9989'))
  })

  it('turns the pages and stops at the ends', async () => {
    api({
      [LIST]: [
        200,
        {
          ...pageOf([summary()], 60),
          pagination: { page: 1, limit: 24, total: 60, totalPages: 3 },
        },
      ],
      [OVERVIEW]: [200, { item: counts }],
    })
    const router = open()

    const next = await screen.findByRole('button', { name: 'Keyingi' })
    expect(screen.getByRole('button', { name: 'Oldingi' })).toBeDisabled()
    expect(screen.getByText('1 / 3')).toBeInTheDocument()
    fireEvent.click(next)
    await waitFor(() => expect(router.state.location.search).toBe('?page=2'))
    fireEvent.click(screen.getByRole('button', { name: 'Keyingi' }))
    await waitFor(() => expect(router.state.location.search).toBe('?page=3'))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Keyingi' })).toBeDisabled())
    fireEvent.click(screen.getByRole('button', { name: 'Oldingi' }))
    await waitFor(() => expect(router.state.location.search).toBe('?page=2'))
  })

  it('shows the administrator how many orders wait at each step, each a way to those orders', async () => {
    api({ [LIST]: [200, pageOf([])], [OVERVIEW]: [200, { item: counts }] })
    const router = open()

    const waiting = await screen.findByRole('region', { name: 'Kutayotgan buyurtmalar' })
    expect(
      within(waiting)
        .getAllByRole('button')
        .map((step) => step.textContent),
    ).toEqual(['3Yangi', '1Tasdiqlangan', '0Yig‘ilmoqda', '2Tayyor'])
    fireEvent.click(within(waiting).getByRole('button', { name: /Tayyor/ }))
    await waitFor(() => expect(router.state.location.search).toBe('?status=READY'))
    expect(within(waiting).getByRole('button', { name: /Tayyor/ })).toHaveAttribute(
      'aria-pressed',
      'true',
    )
    // Pressed again, it shows every order once more.
    fireEvent.click(within(waiting).getByRole('button', { name: /Tayyor/ }))
    await waitFor(() => expect(router.state.location.search).toBe(''))
  })

  it('does not ask an employee’s browser for the overview, which the API keeps from them', async () => {
    const calls = api({ [LIST]: [200, pageOf([summary()])] })
    open('/admin/orders', employee)

    const row = await screen.findByRole('link', { name: /Aziz Karimov/ })
    expect(row).not.toHaveTextContent('Qoldi')
    expect(screen.queryByRole('region', { name: 'Kutayotgan buyurtmalar' })).toBeNull()
    expect(calls.map((call) => call.path)).toEqual(['/api/admin/orders?page=1&limit=24'])
  })

  it('opens an order remembering the list it came from', async () => {
    api({ [LIST]: [200, pageOf([summary()])], [OVERVIEW]: [200, { item: counts }] })
    open('/admin/orders?status=NEW')

    fireEvent.click(await screen.findByRole('link', { name: /Aziz Karimov/ }))

    expect(
      await screen.findByText(`at /admin/orders/${ORDER} {"from":"?status=NEW"}`),
    ).toBeInTheDocument()
  })

  it('tells an employee without the permission so, instead of offering to try again', async () => {
    api({ [LIST]: failure(403, 'FORBIDDEN') })
    open('/admin/orders', employee)

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Buyurtmalarni ko‘rishga ruxsatingiz yo‘q.',
    )
    expect(screen.queryByRole('button', { name: 'Qayta urinish' })).toBeNull()
  })

  it('offers to try again when the list could not be read, and asks again while busy', async () => {
    const calls = api({
      [LIST]: [failure(409, 'ORDER_BUSY'), failure(500, 'INTERNAL'), [200, pageOf([summary()])]],
      [OVERVIEW]: [200, { item: counts }],
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Qayta urinish' }))

    expect(await screen.findByRole('link', { name: /Aziz Karimov/ })).toBeInTheDocument()
    expect(asked(calls)).toHaveLength(3)
  })
})
