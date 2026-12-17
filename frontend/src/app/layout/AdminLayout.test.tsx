import { screen } from '@testing-library/react'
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
    expect(screen.getByText('Administrator')).toBeInTheDocument()
    const sections = screen.getByRole('navigation', { name: 'Boshqaruv bo‘limlari' })
    expect(
      [...sections.querySelectorAll('a')].map((link) => [link.textContent, link.pathname]),
    ).toEqual([
      ['Umumiy', '/admin'],
      ['Mahsulotlar', '/admin/products'],
      ['Kategoriyalar', '/admin/categories'],
      ['Hisoblar', '/admin/accounts'],
      ['Xodimlar', '/admin/employees'],
      ['Rollar', '/admin/roles'],
      ['Do‘konga o‘tish', '/'],
    ])
    expect(screen.getByRole('link', { name: 'Umumiy' })).toHaveAttribute('aria-current', 'page')
  })

  it('does not offer an employee the accounts', async () => {
    api({ 'GET /api/auth/session': [200, sessionOf(employee)] })
    show(routes, '/admin')

    expect(await screen.findByText('inside for Dilnoza')).toBeInTheDocument()
    expect(screen.getByText('Xodim')).toBeInTheDocument()
    for (const section of ['Mahsulotlar', 'Kategoriyalar', 'Hisoblar', 'Xodimlar', 'Rollar']) {
      expect(screen.queryByRole('link', { name: section })).toBeNull()
    }
  })

  it('signs out with the session’s CSRF token and leaves the workspace', async () => {
    const calls = api({
      'GET /api/auth/session': [200, sessionOf(administrator)],
      'POST /api/auth/logout': [200, { ok: true }],
    })
    show(routes, '/admin')

    ;(await screen.findByRole('button', { name: 'Chiqish' })).click()

    expect(await screen.findByText('staff sign-in')).toBeInTheDocument()
    expect(calls.find((call) => call.method === 'POST')).toMatchObject({
      path: '/api/auth/logout',
      csrf: 'c'.repeat(43),
    })
  })
})
