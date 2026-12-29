import { fireEvent, screen, waitFor } from '@testing-library/react'
import { Outlet } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { administrator, api, failure, sessionOf, show } from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { balance, CUSTOMER } from '../testing'
import { FinanceCustomersPage } from './FinanceCustomersPage'

const LIST = 'GET /api/admin/finance/customers'
const OTHER = '3d8c88ec-d781-46d5-9f2b-bf171ea1a14f'
const page = (items: unknown[], total = items.length, at = 1, totalPages = 1) => ({
  items,
  pagination: { page: at, limit: 24, total, totalPages },
})

function open(path = '/admin/finance') {
  const workspace: Workspace = { session: sessionOf(administrator) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { path: 'finance', element: <FinanceCustomersPage /> },
          { path: 'finance/:customerId', element: <p>the account</p> },
        ],
      },
    ],
    path,
  )
}
const rows = () =>
  [...document.querySelectorAll('main li, ul li')].map((row) => [
    row.textContent,
    row.querySelector('a')?.getAttribute('href'),
  ])

afterEach(() => vi.unstubAllGlobals())

describe('FinanceCustomersPage', () => {
  it('lists the customers with what each owes and leads to their accounts', async () => {
    const calls = api({
      [LIST]: [
        200,
        page([
          balance(),
          balance({ id: OTHER, displayName: 'Bobur', phone: null, balanceUzs: '0' }),
        ]),
      ],
    })
    open()

    expect(await screen.findByText('Mijozlar: 2')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Moliya' })).toBeInTheDocument()
    expect(rows()).toEqual([
      ['Aziz Karimov200 000 so‘m+998901234567', `/admin/finance/${CUSTOMER}`],
      ['BoburQarzi yo‘q', `/admin/finance/${OTHER}`],
    ])
    expect(screen.getByText('200 000 so‘m')).toHaveAttribute('data-owed', 'true')
    expect(screen.getByText('Qarzi yo‘q')).toHaveAttribute('data-owed', 'false')
    expect(screen.queryByRole('navigation', { name: 'Sahifalar' })).toBeNull()
    expect(calls.map((call) => call.path)).toEqual(['/api/admin/finance/customers?page=1&limit=24'])
  })

  it('searches by what was typed, from the first page, and keeps it in the address', async () => {
    const calls = api({ [LIST]: [200, page([balance()], 30, 1, 2)] })
    const router = open('/admin/finance?page=2')

    await screen.findByText('Mijozlar: 30')
    fireEvent.change(screen.getByRole('searchbox', { name: 'Ism yoki telefon' }), {
      target: { value: '  Aziz K ' },
    })
    fireEvent.click(screen.getByRole('button', { name: 'Qidirish' }))

    await waitFor(() => expect(calls).toHaveLength(2))
    expect(calls.map((call) => call.path)).toEqual([
      '/api/admin/finance/customers?page=2&limit=24',
      '/api/admin/finance/customers?page=1&limit=24&search=Aziz+K',
    ])
    expect(router.state.location.search).toBe('?q=Aziz+K')
    expect(screen.getByRole('searchbox')).toHaveValue('Aziz K')
  })

  it('reads the search and the page from the address, and steps through the pages', async () => {
    const calls = api({ [LIST]: [200, page([balance()], 60, 2, 3)] })
    const router = open('/admin/finance?q=aziz&page=2')

    await screen.findByText('Mijozlar: 60')
    expect(screen.getByRole('searchbox')).toHaveValue('aziz')
    expect(screen.getByText('2 / 3')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Keyingi' }))

    await waitFor(() => expect(router.state.location.search).toBe('?q=aziz&page=3'))
    fireEvent.click(await screen.findByRole('button', { name: 'Oldingi' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Oldingi' }))

    await waitFor(() => expect(router.state.location.search).toBe('?q=aziz'))
    expect(calls.map((call) => call.path)).toEqual([
      '/api/admin/finance/customers?page=2&limit=24&search=aziz',
      '/api/admin/finance/customers?page=3&limit=24&search=aziz',
      '/api/admin/finance/customers?page=2&limit=24&search=aziz',
      '/api/admin/finance/customers?page=1&limit=24&search=aziz',
    ])
  })

  it('does not step before the first page or past the last', async () => {
    api({ [LIST]: [[200, page([balance()], 30, 1, 2)]] })
    open()

    expect(await screen.findByRole('button', { name: 'Oldingi' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Keyingi' })).toBeEnabled()
  })

  it('does not step past the last page', async () => {
    api({ [LIST]: [[200, page([balance()], 30, 2, 2)]] })
    open('/admin/finance?page=2')

    expect(await screen.findByRole('button', { name: 'Keyingi' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Oldingi' })).toBeEnabled()
  })

  it('reads a page that is no number as the first, and a search too long cut short', async () => {
    const calls = api({ [LIST]: [200, page([])] })
    open(`/admin/finance?page=abc&q=${'x'.repeat(170)}`)

    expect(await screen.findByText('Bunday mijoz topilmadi.')).toBeInTheDocument()
    expect(calls[0]?.path).toBe(
      `/api/admin/finance/customers?page=1&limit=24&search=${'x'.repeat(160)}`,
    )
  })

  it.each([
    [failure(403, 'FORBIDDEN'), 'Bu bo‘lim faqat administrator uchun.'],
    [failure(500, 'FINANCE_INTEGRITY'), 'Bu hisob yozuvlarini administrator tekshirishi kerak.'],
    [failure(400, 'INVALID_REQUEST'), 'So‘rov qabul qilinmadi. Maydonlarni tekshiring.'],
  ])('says why the list was refused', async (answer, text) => {
    api({ [LIST]: answer })
    open()

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(screen.queryByRole('button', { name: 'Qayta urinish' })).toBeNull()
  })

  it('offers to try again when the list could not be reached', async () => {
    api({
      [LIST]: [
        [0, null],
        [200, page([balance()])],
      ],
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Qayta urinish' }))

    expect(await screen.findByText('Aziz Karimov')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).toBeNull()
  })
})
