import { fireEvent, screen, waitFor } from '@testing-library/react'
import { Outlet } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { administrator, api, employee, failure, sessionOf, show } from '../testing/workspace'
import type { Workspace } from '../workspace'
import { AdminHomePage } from './AdminHomePage'

function open(signedIn: typeof administrator) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [{ index: true, element: <AdminHomePage /> }],
      },
    ],
    '/admin',
  )
}
const access = (permissions: string[], headAdministrator = false) =>
  [
    200,
    { headAdministrator, employeeId: headAdministrator ? null : employee.employeeId, permissions },
  ] as const

afterEach(() => {
  vi.unstubAllGlobals()
  localStorage.clear()
})

describe('AdminHomePage', () => {
  it('says who is signed in and as what, and that the administrator may do everything', async () => {
    api({ 'GET /api/admin/access': access(['catalog.read'], true) })
    open(administrator)

    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('Salom, Obo Admin')
    expect(screen.getByText('Administrator')).toBeInTheDocument()
    // The initial is decoration: the name beside it already says it.
    expect(screen.getByText('O')).toHaveAttribute('aria-hidden', 'true')
    expect(
      await screen.findByText('Siz administratorsiz: barcha ruxsatlar sizda.'),
    ).toBeInTheDocument()
    expect(screen.queryByRole('list')).toBeNull()
    // The sections are the frame's to list, once.
    expect(screen.queryByRole('link')).toBeNull()
  })

  it('tells an employee in words what they may do', async () => {
    api({ 'GET /api/admin/access': access(['orders.pick', 'customers.lookup']) })
    open(employee)

    expect(await screen.findByText('Buyurtmani terish')).toBeInTheDocument()
    expect(screen.getByText('Mijozni qidirish')).toBeInTheDocument()
    expect(screen.getAllByRole('listitem')).toHaveLength(2)
    expect(screen.getByText('Xodim')).toBeInTheDocument()
  })

  it('tells an employee without a role whom to ask', async () => {
    api({ 'GET /api/admin/access': access([]) })
    open(employee)

    expect(
      await screen.findByText('Sizga hali rol berilmagan. Administratorga murojaat qiling.'),
    ).toBeInTheDocument()
  })

  it('asks again when the API was too busy to answer', async () => {
    const calls = api({
      'GET /api/admin/access': [failure(409, 'RBAC_STALE'), access(['prices.read'])],
    })
    open(employee)

    expect(await screen.findByText('Narxlarni ko‘rish', {}, { timeout: 4000 })).toBeInTheDocument()
    expect(calls).toHaveLength(2)
  })

  it('offers another try when the answer cannot be read', async () => {
    api({ 'GET /api/admin/access': failure(500, 'INTERNAL_ERROR') })
    open(employee)

    expect(await screen.findByRole('button', { name: 'Qayta urinish' })).toBeInTheDocument()
  })

  it('changes the language of the workspace from its own row', async () => {
    api({ 'GET /api/admin/access': access([], true) })
    open(administrator)

    const language = screen.getByLabelText('Interfeys tili')
    expect(language).toHaveValue('uz')
    expect([...language.querySelectorAll('option')].map((option) => option.value)).toEqual([
      'uz',
      'uzc',
      'ru',
      'en',
    ])
    fireEvent.change(language, { target: { value: 'en' } })

    expect(await screen.findByRole('heading', { name: 'Appearance' })).toBeInTheDocument()
    expect(screen.getByLabelText('Interface language')).toHaveValue('en')
    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('Hello, Obo Admin')
  })

  it('switches between night and day with one switch that says which is on', async () => {
    api({ 'GET /api/admin/access': access([], true) })
    open(administrator)

    const night = screen.getByRole('checkbox', { name: 'Tungi rejim' })
    expect(night).toBeChecked()
    fireEvent.click(night)

    expect(night).not.toBeChecked()
    await waitFor(() => expect(document.documentElement.dataset.theme).toBe('day'))
    fireEvent.click(night)

    expect(night).toBeChecked()
    await waitFor(() => expect(document.documentElement.dataset.theme).toBe('night'))
  })

  it('signs out with the session’s CSRF token', async () => {
    const calls = api({
      'GET /api/admin/access': access([], true),
      'POST /api/auth/logout': [200, { ok: true }],
    })
    open(administrator)

    fireEvent.click(screen.getByRole('button', { name: 'Chiqish' }))

    await waitFor(() =>
      expect(calls.filter((call) => call.method === 'POST')).toMatchObject([
        { path: '/api/auth/logout', csrf: 'c'.repeat(43) },
      ]),
    )
  })

  it('cannot be asked to sign out a second time while the first is on its way', async () => {
    api({ 'GET /api/admin/access': access([], true) })
    const answered = fetch
    let finish: (response: Response) => void = () => undefined
    vi.stubGlobal(
      'fetch',
      vi.fn<typeof fetch>((input, init) =>
        init?.method === 'POST'
          ? new Promise<Response>((resolve) => (finish = resolve))
          : answered(input, init),
      ),
    )
    open(administrator)

    const out = screen.getByRole('button', { name: 'Chiqish' })
    fireEvent.click(out)

    await waitFor(() => expect(out).toBeDisabled())
    finish(new Response(JSON.stringify({ ok: true }), { status: 200 }))
    await waitFor(() => expect(out).toBeEnabled())
  })
})
