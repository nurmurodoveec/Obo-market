import { fireEvent, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { api, employee, failure, sessionOf, show, user } from '../testing/workspace'
import { AdminPasswordPage } from './AdminPasswordPage'

const routes = [
  { path: '/admin/password', element: <AdminPasswordPage /> },
  { path: '/admin/login', element: <p>staff sign-in</p> },
  { path: '/admin', element: <p>the workspace</p> },
]
const withTemporaryPassword = sessionOf({ ...employee, mustChangePassword: true })

function change(current: string, next: string) {
  fireEvent.change(screen.getByLabelText('Joriy parol'), { target: { value: current } })
  fireEvent.change(screen.getByLabelText('Yangi parol'), { target: { value: next } })
  fireEvent.submit(screen.getByRole('button', { name: 'Parolni saqlash' }).closest('form')!)
}

afterEach(() => vi.unstubAllGlobals())

describe('AdminPasswordPage', () => {
  it('replaces a temporary password and opens the workspace', async () => {
    const calls = api({
      'GET /api/auth/session': [200, withTemporaryPassword],
      'POST /api/auth/change-password': [200, sessionOf(employee)],
    })
    show(routes, '/admin/password')

    expect(await screen.findByText(/Vaqtinchalik parol bilan kirdingiz/)).toBeInTheDocument()
    expect(screen.getByText('Kamida 12 belgi.')).toBeInTheDocument()
    expect(screen.getByLabelText('Yangi parol')).toHaveAttribute('minlength', '12')
    // No way round it: someone with a temporary password gets no link back to the workspace.
    expect(screen.queryByRole('link')).toBeNull()
    change('temporary-one', 'my-own-long-password')

    expect(await screen.findByText('the workspace')).toBeInTheDocument()
    expect(calls.at(-1)).toMatchObject({
      path: '/api/auth/change-password',
      csrf: 'c'.repeat(43),
      body: { currentPassword: 'temporary-one', newPassword: 'my-own-long-password' },
    })
  })

  it('refuses the same password again without asking the API', async () => {
    const calls = api({ 'GET /api/auth/session': [200, withTemporaryPassword] })
    show(routes, '/admin/password')

    await screen.findByLabelText('Joriy parol')
    change('the-same-password', 'the-same-password')

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Yangi parol joriy paroldan farq qilsin.',
    )
    expect(calls.filter((call) => call.method === 'POST')).toHaveLength(0)
  })

  it('explains a password that is too short for staff', async () => {
    api({
      'GET /api/auth/session': [200, withTemporaryPassword],
      'POST /api/auth/change-password': failure(400, 'INVALID_PASSWORD'),
    })
    show(routes, '/admin/password')

    await screen.findByLabelText('Joriy parol')
    change('temporary-one', 'short')

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Parol 12 tadan 128 tagacha belgidan iborat bo‘lsin.',
    )
  })

  it('is not for customers or for visitors who are not signed in', async () => {
    api({ 'GET /api/auth/session': [200, sessionOf(user())] })
    show(routes, '/admin/password')

    expect(await screen.findByText('staff sign-in')).toBeInTheDocument()
  })
})
