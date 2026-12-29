import { screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  administrator,
  api,
  employee,
  failure,
  sessionOf,
  show,
  user,
} from '@/features/admin/testing/workspace'
import { AdminHomePage } from '@/features/admin/pages/AdminHomePage'
import { useWorkspace } from '@/features/admin/workspace'
import { AdminLayout } from './AdminLayout'

function Inside() {
  return <p>inside for {useWorkspace().session.user.displayName}</p>
}
const routes = [
  { path: '/admin/login', element: <p>staff sign-in</p> },
  { path: '/admin/password', element: <p>set a password</p> },
  { path: '/admin', element: <AdminLayout />, children: [{ index: true, element: <Inside /> }] },
]

afterEach(() => vi.unstubAllGlobals())

describe('AdminLayout', () => {
  it('sends a visitor who is not signed in to the staff sign-in', async () => {
    api({ 'GET /api/auth/session': failure(401, 'UNAUTHENTICATED') })
    show(routes, '/admin')

    expect(await screen.findByText('staff sign-in')).toBeInTheDocument()
  })

  it('does not let a customer in', async () => {
    api({ 'GET /api/auth/session': [200, sessionOf(user())] })
    show(routes, '/admin')

    expect(await screen.findByText('staff sign-in')).toBeInTheDocument()
    expect(screen.queryByText(/inside/)).toBeNull()
  })

  it('sends staff with a temporary password to replace it first', async () => {
    api({
      'GET /api/auth/session': [200, sessionOf({ ...employee, mustChangePassword: true })],
    })
    show(routes, '/admin')

    expect(await screen.findByText('set a password')).toBeInTheDocument()
  })

  it('shows the administrator every section and hands the page the session', async () => {
    api({ 'GET /api/auth/session': [200, sessionOf(administrator)] })
    show(routes, '/admin')

    expect(await screen.findByText('inside for Obo Admin')).toBeInTheDocument()
    const sections = screen.getByRole('navigation', { name: 'Boshqaruv bo‘limlari' })
    expect(
      [...sections.querySelectorAll('a')].map((link) => [link.textContent, link.pathname]),
    ).toEqual([
      ['Umumiy', '/admin'],
      ['Buyurtmalar', '/admin/orders'],
      ['Moliya', '/admin/finance'],
      ['Mahsulotlar', '/admin/products'],
      ['Kategoriyalar', '/admin/categories'],
      ['Hisoblar', '/admin/accounts'],
      ['Xodimlar', '/admin/employees'],
      ['Rollar', '/admin/roles'],
      ['Do‘konga o‘tish', '/'],
    ])
    expect(screen.getByRole('link', { name: 'Umumiy' })).toHaveAttribute('aria-current', 'page')
    // Four groups: the first page, the orders, the administrator's sections, the way to the shop.
    expect(
      [...sections.querySelectorAll('ul')].map((group) => group.querySelectorAll('a').length),
    ).toEqual([1, 1, 6, 1])
  })

  it('marks the open section, and says when the page is the list of sections itself', async () => {
    api({ 'GET /api/auth/session': [200, sessionOf(administrator)] })
    show(
      [
        {
          path: '/admin',
          element: <AdminLayout />,
          children: [
            { index: true, element: <p>first page</p> },
            { path: 'products/:id', element: <p>one product</p> },
          ],
        },
      ],
      '/admin/products/7',
    )

    expect(await screen.findByText('one product')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Mahsulotlar' })).toHaveAttribute(
      'aria-current',
      'page',
    )
    expect(screen.getByRole('link', { name: 'Umumiy' })).not.toHaveAttribute('aria-current')
    // A phone shows the sections only on the first page; the frame says which page this is.
    const frame = screen.getByRole('main').parentElement
    expect(frame).toHaveAttribute('data-list', 'false')
    expect(frame).toHaveAttribute('data-skin', 'workspace')

    screen.getByRole('link', { name: 'obo Boshqaruv' }).click()

    expect(await screen.findByText('first page')).toBeInTheDocument()
    expect(frame).toHaveAttribute('data-list', 'true')
  })

  it('does not offer an employee the accounts, nor orders their roles do not let them see', async () => {
    const calls = api({
      'GET /api/auth/session': [200, sessionOf(employee)],
      'GET /api/admin/access': [
        200,
        {
          headAdministrator: false,
          employeeId: employee.employeeId,
          permissions: ['orders.update'],
        },
      ],
    })
    show(routes, '/admin')

    expect(await screen.findByText('inside for Dilnoza')).toBeInTheDocument()
    for (const section of [
      'Moliya',
      'Mahsulotlar',
      'Kategoriyalar',
      'Hisoblar',
      'Xodimlar',
      'Rollar',
    ]) {
      expect(screen.queryByRole('link', { name: section })).toBeNull()
    }
    // No empty group is left where the administrator's sections would be.
    const sections = screen.getByRole('navigation', { name: 'Boshqaruv bo‘limlari' })
    expect([...sections.querySelectorAll('a')].map((link) => link.textContent)).toEqual([
      'Umumiy',
      'Do‘konga o‘tish',
    ])
    expect(sections.querySelectorAll('ul')).toHaveLength(2)
    await waitFor(() =>
      expect(calls.map((call) => call.path)).toEqual(['/api/auth/session', '/api/admin/access']),
    )
    expect(screen.queryByRole('link', { name: 'Buyurtmalar' })).toBeNull()
  })

  it.each(['orders.read.all', 'orders.read.own'])(
    'offers an employee the orders when their roles carry %s',
    async (permission) => {
      api({
        'GET /api/auth/session': [200, sessionOf(employee)],
        'GET /api/admin/access': [
          200,
          { headAdministrator: false, employeeId: employee.employeeId, permissions: [permission] },
        ],
      })
      show(routes, '/admin')

      expect(await screen.findByRole('link', { name: 'Buyurtmalar' })).toHaveAttribute(
        'href',
        '/admin/orders',
      )
      const sections = screen.getByRole('navigation', { name: 'Boshqaruv bo‘limlari' })
      expect([...sections.querySelectorAll('a')].map((link) => link.textContent)).toEqual([
        'Umumiy',
        'Buyurtmalar',
        'Do‘konga o‘tish',
      ])
    },
  )

  it('does not ask the administrator’s browser what an employee may do', async () => {
    const calls = api({ 'GET /api/auth/session': [200, sessionOf(administrator)] })
    show(routes, '/admin')

    await screen.findByRole('link', { name: 'Buyurtmalar' })
    expect(calls.map((call) => call.path)).toEqual(['/api/auth/session'])
  })

  it('lets the first page sign out, and then lets nobody in', async () => {
    const calls = api({
      'GET /api/auth/session': [200, sessionOf(administrator)],
      'GET /api/admin/access': [
        200,
        { headAdministrator: true, employeeId: null, permissions: [] },
      ],
      'POST /api/auth/logout': [200, { ok: true }],
    })
    show(
      [
        { path: '/admin/login', element: <p>staff sign-in</p> },
        {
          path: '/admin',
          element: <AdminLayout />,
          children: [{ index: true, element: <AdminHomePage /> }],
        },
      ],
      '/admin',
    )

    ;(await screen.findByRole('button', { name: 'Chiqish' })).click()

    expect(await screen.findByText('staff sign-in')).toBeInTheDocument()
    expect(calls.find((call) => call.method === 'POST')).toMatchObject({
      path: '/api/auth/logout',
      csrf: 'c'.repeat(43),
    })
  })
})
