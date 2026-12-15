import { fireEvent, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { administrator, api, employee, failure, sessionOf, show, user } from '../testing/workspace'
import { AdminLoginPage } from './AdminLoginPage'

const routes = [
  { path: '/admin/login', element: <AdminLoginPage /> },
  { path: '/admin', element: <p>the workspace</p> },
  { path: '/', element: <p>the shop</p> },
]
const guest = failure(401, 'UNAUTHENTICATED')

function signIn(login: string, password: string) {
  fireEvent.change(screen.getByLabelText('Login'), { target: { value: login } })
  fireEvent.change(screen.getByLabelText('Parol'), { target: { value: password } })
  fireEvent.submit(screen.getByRole('button', { name: 'Kirish' }).closest('form')!)
}

afterEach(() => vi.unstubAllGlobals())

describe('AdminLoginPage', () => {
  it('signs an employee in by login and opens the workspace', async () => {
    const calls = api({
      'GET /api/auth/session': guest,
      'POST /api/auth/login': [200, sessionOf(employee)],
    })
    show(routes, '/admin/login')

    await screen.findByRole('heading', { name: 'Xodimlar uchun kirish' })
    expect(screen.getByRole('radio', { name: 'Xodim' })).toBeChecked()
    signIn('dilnoza.kassa', 'a-long-staff-password')

    expect(await screen.findByText('the workspace')).toBeInTheDocument()
    expect(calls.at(-1)).toMatchObject({
      method: 'POST',
      path: '/api/auth/login',
      body: { role: 'EMPLOYEE', identifier: 'dilnoza.kassa', password: 'a-long-staff-password' },
    })
  })

  it('signs the administrator in when that is chosen', async () => {
    const calls = api({
      'GET /api/auth/session': guest,
      'POST /api/auth/login': [200, sessionOf(administrator)],
    })
    show(routes, '/admin/login')

    fireEvent.click(await screen.findByRole('radio', { name: 'Administrator' }))
    signIn('owner', 'a-long-staff-password')

    expect(await screen.findByText('the workspace')).toBeInTheDocument()
    expect(calls.at(-1)?.body).toMatchObject({ role: 'ADMIN', identifier: 'owner' })
  })

  it('says that the login or the password is wrong, without saying which', async () => {
    api({
      'GET /api/auth/session': guest,
      'POST /api/auth/login': failure(401, 'INVALID_CREDENTIALS'),
    })
    show(routes, '/admin/login')

    await screen.findByLabelText('Login')
    signIn('dilnoza.kassa', 'wrong')

    expect(await screen.findByRole('alert')).toHaveTextContent('Login yoki parol noto‘g‘ri.')
    expect(screen.queryByText('the workspace')).toBeNull()
  })

  it('says when there were too many attempts', async () => {
    api({ 'GET /api/auth/session': guest, 'POST /api/auth/login': failure(429, 'RATE_LIMITED') })
    show(routes, '/admin/login')

    await screen.findByLabelText('Login')
    signIn('dilnoza.kassa', 'wrong')

    expect(await screen.findByRole('alert')).toHaveTextContent('Urinishlar juda ko‘p')
  })

  it('passes staff who are already signed in straight on', async () => {
    api({ 'GET /api/auth/session': [200, sessionOf(employee)] })
    show(routes, '/admin/login')

    expect(await screen.findByText('the workspace')).toBeInTheDocument()
  })

  it('tells a signed-in customer that this is for staff, and lets them sign out here', async () => {
    const calls = api({
      'GET /api/auth/session': [200, sessionOf(user())],
      'POST /api/auth/logout': [200, { ok: true }],
    })
    show(routes, '/admin/login')

    expect(
      await screen.findByText('Bu bo‘lim xodimlar uchun. Siz mijoz sifatida kirgansiz.'),
    ).toBeInTheDocument()
    expect(screen.queryByLabelText('Login')).toBeNull()
    expect(screen.getByRole('link', { name: 'Do‘konga o‘tish' })).toHaveAttribute('href', '/')

    fireEvent.click(screen.getByRole('button', { name: 'Chiqish' }))

    expect(await screen.findByLabelText('Login')).toBeInTheDocument()
    expect(calls.at(-1)).toMatchObject({ path: '/api/auth/logout', csrf: 'c'.repeat(43) })
  })
})
