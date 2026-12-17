import { screen } from '@testing-library/react'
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

afterEach(() => vi.unstubAllGlobals())

describe('AdminHomePage', () => {
  it('greets the administrator and leads to the products and the accounts', async () => {
    api({ 'GET /api/admin/access': access(['catalog.read'], true) })
    open(administrator)

    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('Salom, Obo Admin')
    expect(screen.getByRole('link', { name: /Mijozlar va hisoblar/ })).toHaveAttribute(
      'href',
      '/admin/accounts',
    )
    expect(screen.getByRole('link', { name: /^Mahsulotlar/ })).toHaveAttribute(
      'href',
      '/admin/products',
    )
    expect(
      await screen.findByText('Siz administratorsiz: barcha ruxsatlar sizda.'),
    ).toBeInTheDocument()
    expect(screen.queryByRole('list')).toBeNull()
  })

  it('tells an employee in words what they may do', async () => {
    api({ 'GET /api/admin/access': access(['orders.pick', 'customers.lookup']) })
    open(employee)

    expect(await screen.findByText('Buyurtmani terish')).toBeInTheDocument()
    expect(screen.getByText('Mijozni qidirish')).toBeInTheDocument()
    expect(screen.getAllByRole('listitem')).toHaveLength(2)
    expect(screen.queryByRole('link', { name: /Mijozlar va hisoblar/ })).toBeNull()
    expect(screen.queryByRole('link', { name: /^Mahsulotlar/ })).toBeNull()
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
})
