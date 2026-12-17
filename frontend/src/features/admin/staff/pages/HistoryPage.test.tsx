import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Outlet } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { administrator, api, employee, pageOf, sessionOf, show } from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { HistoryPage } from './HistoryPage'

const ID = '5e000000-0000-4000-8000-000000000001'
const HISTORY = `GET /api/admin/access-history/${ID}`
const entry = (patch: Record<string, unknown>) => ({
  id: '5a000000-0000-4000-8000-000000000001',
  actorId: '5c0000ad-0000-4000-8000-0000000000ad',
  action: 'EMPLOYEE_DISABLED',
  entityType: 'Employee',
  entityId: ID,
  reason: 'Ta’tilda',
  before: { enabled: true, version: 2 },
  after: { enabled: false, version: 3, sessionsRevoked: true },
  createdAt: '2026-12-15T14:06:00.000Z',
  ...patch,
})

function open(path: string, signedIn = administrator) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { index: true, element: <p>workspace home</p> },
          { path: 'history/:id', element: <HistoryPage /> },
        ],
      },
    ],
    path,
  )
}

afterEach(() => vi.unstubAllGlobals())

describe('HistoryPage', () => {
  it('tells each change in words: what, when, what was different, and why', async () => {
    api({
      [HISTORY]: [
        200,
        pageOf([
          entry({}),
          entry({
            id: '5a000000-0000-4000-8000-000000000002',
            action: 'EMPLOYEE_ROLE_UPDATED',
            entityType: 'EmployeeRole',
            reason: 'Topshirish qo‘shildi',
            before: { name: 'Terimchi', active: true, permissions: ['orders.pick'] },
            after: {
              name: 'Terimchi',
              active: true,
              permissions: ['orders.pick', 'orders.issue'],
              affectedEmployeeCount: 2,
              sessionsRevoked: true,
            },
          }),
        ]),
      ],
    })
    open(`/admin/history/${ID}`)

    const [disabled, role] = await screen.findAllByRole('listitem')
    expect(within(disabled!).getByRole('heading')).toHaveTextContent('Xodim o‘chirildi')
    expect(within(disabled!).getByText('15.12.2026, 19:06')).toBeInTheDocument()
    expect(within(disabled!).getByText('Kirish').nextElementSibling).toHaveTextContent(
      'ochiq yopiq',
    )
    expect(within(disabled!).getByText('Xodim tizimdan chiqarildi.')).toBeInTheDocument()
    expect(within(disabled!).getByText('Sabab: Ta’tilda')).toBeInTheDocument()

    expect(within(role!).getByRole('heading')).toHaveTextContent('Rol o‘zgartirildi')
    expect(within(role!).getByText('Ruxsatlar').nextElementSibling).toHaveTextContent(
      'Buyurtmani terish Buyurtmani terish, Buyurtmani topshirish',
    )
    expect(
      within(role!).getByText('Tizimdan chiqarilgan xodimlar').nextElementSibling,
    ).toHaveTextContent('2')
    // The name and the state did not change, so they are not repeated.
    expect(within(role!).queryByText('Nom')).toBeNull()
    expect(within(role!).queryByText('Rol holati')).toBeNull()
  })

  it('shows an action it does not know by its recorded name', async () => {
    api({
      [HISTORY]: [200, pageOf([entry({ action: 'EMPLOYEE_MERGED', before: null, after: {} })])],
    })
    open(`/admin/history/${ID}`)

    expect(await screen.findByRole('heading', { name: 'EMPLOYEE_MERGED' })).toBeInTheDocument()
  })

  it('says so when nothing has been recorded, and pages through a long record', async () => {
    const calls = api({
      [HISTORY]: [
        [200, pageOf([])],
        [200, pageOf([entry({})], 60)],
      ],
    })
    const router = open(`/admin/history/${ID}`)

    expect(await screen.findByText('Hali o‘zgarish yozilmagan.')).toBeInTheDocument()
    await router.navigate(`/admin/history/${ID}?page=2`)
    await screen.findByText('2 / 3')
    expect(calls.at(-1)?.path).toBe(`/api/admin/access-history/${ID}?page=2&limit=24`)
    fireEvent.click(screen.getByRole('button', { name: 'Oldingi' }))
    await waitFor(() => expect(router.state.location.search).toBe(''))
  })

  it('does not ask the API about something that is not an id, or for an employee', async () => {
    const calls = api({})
    open('/admin/history/not-an-id')
    expect(await screen.findByText('workspace home')).toBeInTheDocument()

    open(`/admin/history/${ID}`, employee)
    expect(await screen.findAllByText('workspace home')).toHaveLength(2)
    expect(calls).toHaveLength(0)
  })

  it.each([
    ['employees', 'Xodimlar', '/admin/employees'],
    ['roles', 'Rollar', '/admin/roles'],
  ])('leads back to the %s it was opened from, on every page of it', async (source, label, to) => {
    api({ [HISTORY]: [200, pageOf([entry({})], 60)] })
    const router = open(`/admin/history/${ID}`)
    await router.navigate(`/admin/history/${ID}`, { state: source, replace: true })

    expect(await screen.findByRole('link', { name: label })).toHaveAttribute('href', to)
    fireEvent.click(screen.getByRole('button', { name: 'Keyingi' }))
    await screen.findByText('2 / 3')

    expect(screen.getByRole('link', { name: label })).toHaveAttribute('href', to)
    fireEvent.click(screen.getByRole('button', { name: 'Oldingi' }))
    await screen.findByText('1 / 3')

    expect(screen.getByRole('link', { name: label })).toHaveAttribute('href', to)
    expect(router.state.location.state).toBe(source)
  })

  it.each([undefined, 'products', { from: 'employees' }])(
    'leads back to the sections when it does not know its list (state %j)',
    async (state) => {
      api({ [HISTORY]: [200, pageOf([entry({})])] })
      const router = open(`/admin/history/${ID}`)
      if (state !== undefined) {
        await router.navigate(`/admin/history/${ID}`, { state, replace: true })
      }

      expect(await screen.findByRole('link', { name: 'Boshqaruv' })).toHaveAttribute(
        'href',
        '/admin',
      )
      expect(screen.getAllByRole('link')).toHaveLength(1)
    },
  )
})
