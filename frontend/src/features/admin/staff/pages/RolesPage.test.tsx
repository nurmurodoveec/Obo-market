import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Outlet } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  administrator,
  api,
  CSRF,
  employee,
  failure,
  sessionOf,
  show,
} from '../../testing/workspace'
import type { Call } from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { RolesPage } from './RolesPage'

const ROLES = 'GET /api/admin/roles'
const picker = {
  id: '5d000000-0000-4000-8000-000000000001',
  name: 'Terimchi',
  active: true,
  version: 3,
  permissions: ['orders.pick', 'customers.lookup'],
}
const retired = {
  ...picker,
  id: '5d000000-0000-4000-8000-000000000002',
  name: 'Eski rol',
  active: false,
  permissions: [],
}

function open(signedIn = administrator) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { index: true, element: <p>workspace home</p> },
          { path: 'roles', element: <RolesPage /> },
          { path: 'history/:id', element: <p>history</p> },
        ],
      },
    ],
    '/admin/roles',
  )
}
function review(form: HTMLElement, reason: string) {
  fireEvent.change(within(form).getByLabelText('O‘zgarish sababi'), { target: { value: reason } })
  fireEvent.click(within(form).getByLabelText('O‘zgarishni tasdiqlayman'))
}
const changes = (calls: Call[]) => calls.filter((call) => call.method !== 'GET')

afterEach(() => vi.unstubAllGlobals())

describe('RolesPage', () => {
  it('lists the roles with what each allows, in words', async () => {
    api({ [ROLES]: [200, { items: [retired, picker] }] })
    open()

    const active = await screen.findByRole('listitem', { name: 'Terimchi' })
    const summary = (name: string) => screen.getByRole('button', { name })
    expect(summary('Terimchi')).toHaveAccessibleDescription('Buyurtmani terish Mijozni qidirish')
    expect(summary('Eski rol')).toHaveAccessibleDescription('Nofaol Ruxsat tanlanmagan')
    expect(active).toHaveAttribute('data-muted', 'false')
    expect(screen.getByRole('listitem', { name: 'Eski rol' })).toHaveAttribute('data-muted', 'true')
    // Folded, a row offers nothing; unfolded, it offers its form and its history.
    expect(screen.queryByRole('button', { name: 'Tahrirlash' })).toBeNull()
    fireEvent.click(summary('Terimchi'))
    expect(within(active).getByRole('button', { name: 'Tahrirlash' })).toBeInTheDocument()
    expect(within(active).getByRole('link', { name: 'Tarix' })).toHaveAttribute(
      'href',
      `/admin/history/${picker.id}`,
    )
    // One row is open at a time, and a second tap folds it.
    fireEvent.click(summary('Eski rol'))
    expect(within(active).queryByRole('button', { name: 'Tahrirlash' })).toBeNull()
    fireEvent.click(summary('Eski rol'))
    expect(screen.queryByRole('button', { name: 'Tahrirlash' })).toBeNull()
    expect(screen.getByRole('link', { name: 'Boshqaruv' })).toHaveAttribute('href', '/admin')
  })

  it('tells the history which list it was opened from', async () => {
    api({ [ROLES]: [200, { items: [picker] }] })
    const router = open()

    fireEvent.click(await screen.findByRole('button', { name: 'Terimchi' }))
    fireEvent.click(screen.getByRole('link', { name: 'Tarix' }))

    expect(await screen.findByText('history')).toBeInTheDocument()
    expect(router.state.location.state).toBe('roles')
  })

  it('creates a role with a reason and an explicit confirmation', async () => {
    const calls = api({
      [ROLES]: [
        [200, { items: [] }],
        [200, { items: [picker] }],
      ],
      'POST /api/admin/roles': [201, { item: picker }],
    })
    open()

    expect(await screen.findByText('Hali rol yo‘q.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Rol yaratish' }))
    const form = screen.getByRole('form', { name: 'Yangi rol' })
    expect(within(form).getAllByRole('checkbox')).toHaveLength(16 + 1)
    expect(within(form).queryByLabelText('Faol')).toBeNull()
    fireEvent.change(within(form).getByLabelText('Rol nomi'), { target: { value: '  Terimchi ' } })
    fireEvent.click(within(form).getByLabelText('Narxlarni ko‘rish'))
    fireEvent.click(within(form).getByLabelText('Mijozni qidirish'))
    fireEvent.click(within(form).getByLabelText('Buyurtmani terish'))
    review(form, '  Yangi smena  ')
    fireEvent.submit(form)

    expect(await screen.findByRole('listitem', { name: 'Terimchi' })).toBeInTheDocument()
    expect(screen.queryByRole('form')).toBeNull()
    expect(changes(calls)).toEqual([
      {
        method: 'POST',
        path: '/api/admin/roles',
        // Permissions go in the contract's order, whatever the order on the screen or of the clicks.
        body: {
          name: 'Terimchi',
          permissions: ['orders.pick', 'customers.lookup', 'prices.read'],
          reason: 'Yangi smena',
          confirmed: true,
        },
        csrf: CSRF,
      },
    ])
  })

  it('edits a role on the version it was showing and warns who will be signed out', async () => {
    const calls = api({
      [ROLES]: [200, { items: [picker] }],
      [`PATCH /api/admin/roles/${picker.id}`]: [200, { item: { ...picker, version: 4 } }],
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Terimchi' }))
    fireEvent.click(screen.getByRole('button', { name: 'Tahrirlash' }))
    const form = screen.getByRole('form', { name: 'Rolni tahrirlash' })
    expect(within(form).getByLabelText('Rol nomi')).toHaveValue('Terimchi')
    expect(within(form).getByLabelText('Buyurtmani terish')).toBeChecked()
    expect(within(form).getByLabelText('Katalogni ko‘rish')).not.toBeChecked()
    expect(within(form).getByLabelText('Faol')).toBeChecked()
    expect(within(form).getByText(/barcha xodimlar tizimdan chiqariladi/)).toBeInTheDocument()
    fireEvent.click(within(form).getByLabelText('Mijozni qidirish'))
    fireEvent.click(within(form).getByLabelText('Faol'))
    review(form, 'Vaqtincha to‘xtatildi')
    fireEvent.submit(form)

    await waitFor(() => expect(changes(calls)).toHaveLength(1))
    expect(changes(calls)[0]).toMatchObject({
      method: 'PATCH',
      path: `/api/admin/roles/${picker.id}`,
      body: {
        name: 'Terimchi',
        permissions: ['orders.pick'],
        active: false,
        expectedVersion: 3,
        reason: 'Vaqtincha to‘xtatildi',
        confirmed: true,
      },
      csrf: CSRF,
    })
  })

  it('closes a form filled in on an old version, says why and shows what is true now', async () => {
    const calls = api({
      [ROLES]: [
        [200, { items: [picker] }],
        [200, { items: [{ ...picker, name: 'Katta terimchi', version: 4 }] }],
      ],
      [`PATCH /api/admin/roles/${picker.id}`]: failure(409, 'RBAC_STALE'),
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Terimchi' }))
    fireEvent.click(screen.getByRole('button', { name: 'Tahrirlash' }))
    const form = screen.getByRole('form', { name: 'Rolni tahrirlash' })
    review(form, 'Sabab')
    fireEvent.submit(form)

    expect(await screen.findByRole('alert')).toHaveTextContent('Ma’lumot shu orada o‘zgardi.')
    expect(screen.queryByRole('form')).toBeNull()
    expect(await screen.findByRole('listitem', { name: 'Katta terimchi' })).toBeInTheDocument()
    expect(calls.filter((call) => call.method === 'GET')).toHaveLength(2)
  })

  it('keeps the form open when the name is taken, so it can be corrected', async () => {
    api({
      [ROLES]: [200, { items: [picker] }],
      'POST /api/admin/roles': failure(409, 'ACCOUNT_CONFLICT'),
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Rol yaratish' }))
    const form = screen.getByRole('form', { name: 'Yangi rol' })
    fireEvent.change(within(form).getByLabelText('Rol nomi'), { target: { value: 'terimchi' } })
    review(form, 'Sabab')
    fireEvent.submit(form)

    expect(await within(form).findByRole('alert')).toHaveTextContent('Bu nom yoki login band.')
    expect(within(form).getByLabelText('Rol nomi')).toHaveValue('terimchi')
  })

  it('changes nothing on "cancel"', async () => {
    const calls = api({ [ROLES]: [200, { items: [picker] }] })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Terimchi' }))
    fireEvent.click(screen.getByRole('button', { name: 'Tahrirlash' }))
    fireEvent.click(screen.getByRole('button', { name: 'Bekor qilish' }))

    expect(screen.queryByRole('form')).toBeNull()
    expect(screen.getByRole('button', { name: 'Tahrirlash' })).toBeInTheDocument()
    expect(changes(calls)).toHaveLength(0)
  })

  it('asks again when the API was too busy, and offers a retry when it cannot answer', async () => {
    const calls = api({ [ROLES]: [failure(409, 'RBAC_STALE'), failure(500, 'INTERNAL_ERROR')] })
    open()

    expect(
      await screen.findByRole('button', { name: 'Qayta urinish' }, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(calls).toHaveLength(2)
  })

  it('is closed to an employee, who is not even asked about', async () => {
    const calls = api({})
    open(employee)

    expect(await screen.findByText('workspace home')).toBeInTheDocument()
    expect(calls).toHaveLength(0)
  })
})
