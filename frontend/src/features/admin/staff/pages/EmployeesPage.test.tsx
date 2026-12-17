import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Outlet } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  administrator,
  api,
  CSRF,
  employee,
  failure,
  pageOf,
  sessionOf,
  show,
  TEMPORARY_PASSWORD,
} from '../../testing/workspace'
import type { Call } from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { EmployeesPage } from './EmployeesPage'

const EMPLOYEES = 'GET /api/admin/employees'
const ROLES = 'GET /api/admin/roles'
const picker = { id: '5d000000-0000-4000-8000-000000000001', name: 'Terimchi', active: true }
const cashier = { id: '5d000000-0000-4000-8000-000000000002', name: 'Kassir', active: true }
const retired = { id: '5d000000-0000-4000-8000-000000000003', name: 'Eski rol', active: false }
const role = (reference: typeof picker) => ({ ...reference, version: 1, permissions: [] })
const dilnoza = {
  id: '5e000000-0000-4000-8000-000000000001',
  userId: '5c0000ee-0000-4000-8000-0000000000ee',
  displayName: 'Dilnoza',
  login: 'dilnoza.kassa',
  enabled: true,
  mustChangePassword: false,
  version: 4,
  roles: [picker, retired],
}
const bobur = {
  ...dilnoza,
  id: '5e000000-0000-4000-8000-000000000002',
  displayName: 'Bobur',
  login: 'bobur.ombor',
  enabled: false,
  mustChangePassword: true,
  roles: [],
}
const ONE = `/api/admin/employees/${dilnoza.id}`

function open(path = '/admin/employees', signedIn = administrator) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { index: true, element: <p>workspace home</p> },
          { path: 'employees', element: <EmployeesPage /> },
          { path: 'history/:id', element: <p>history</p> },
        ],
      },
    ],
    path,
  )
}
const card = (name: string) => screen.getByRole('listitem', { name })
/** The closed row itself: the button that says who the employee is and unfolds their changes. */
const summary = (name: string) => screen.getByRole('button', { name })
const unfold = async (name: string) => fireEvent.click(await screen.findByRole('button', { name }))
function review(form: HTMLElement, reason: string) {
  fireEvent.change(within(form).getByLabelText('O‘zgarish sababi'), { target: { value: reason } })
  fireEvent.click(within(form).getByLabelText('O‘zgarishni tasdiqlayman'))
}
const changes = (calls: Call[]) => calls.filter((call) => call.method !== 'GET')

afterEach(() => vi.unstubAllGlobals())

describe('EmployeesPage: the list', () => {
  it('shows each employee with their roles and what matters about their access', async () => {
    api({ [EMPLOYEES]: [200, pageOf([dilnoza, bobur])] })
    open()

    expect(await screen.findByText('Xodimlar: 2')).toBeInTheDocument()
    expect(summary('Dilnoza')).toHaveAccessibleDescription(
      'dilnoza.kassa Terimchi Eski rol · Nofaol',
    )
    expect(summary('Bobur')).toHaveAccessibleDescription(
      'bobur.ombor Rol berilmagan O‘chirilgan Vaqtinchalik parol',
    )
    expect(card('Bobur')).toHaveAttribute('data-muted', 'true')
    expect(card('Dilnoza')).toHaveAttribute('data-muted', 'false')
    // Folded, a row offers nothing: a long list stays a list of names.
    expect(screen.queryByRole('button', { name: 'Rollar' })).toBeNull()
    const offered = (name: string) =>
      within(card(name))
        .getAllByRole('button')
        .filter((button) => button !== summary(name))

    await unfold('Dilnoza')
    expect(offered('Dilnoza').map((button) => button.textContent)).toEqual([
      'Ism va login',
      'Rollar',
      'O‘chirish',
      'Parolni tiklash',
    ])
    expect(offered('Dilnoza').map((button) => button.dataset.danger)).toEqual([
      'false',
      'false',
      'true',
      'false',
    ])
    expect(within(card('Dilnoza')).getByRole('link', { name: 'Tarix' })).toHaveAttribute(
      'href',
      `/admin/history/${dilnoza.id}`,
    )
    await unfold('Bobur')
    expect(offered('Bobur').map((button) => button.textContent)).toEqual([
      'Ism va login',
      'Rollar',
      'Yoqish',
      'Parolni tiklash',
    ])
    expect(offered('Bobur').map((button) => button.dataset.danger)).toEqual([
      'false',
      'false',
      'false',
      'false',
    ])
    // One employee is open at a time, and a second tap folds the row again.
    expect(offered('Dilnoza')).toHaveLength(0)
    expect(summary('Dilnoza')).toHaveAttribute('aria-expanded', 'false')
    await unfold('Bobur')
    expect(screen.queryByRole('button', { name: 'Rollar' })).toBeNull()
    expect(screen.getByRole('link', { name: 'Boshqaruv' })).toHaveAttribute('href', '/admin')
  })

  it('tells the history which list it was opened from', async () => {
    api({ [EMPLOYEES]: [200, pageOf([dilnoza])], [ROLES]: [200, { items: [] }] })
    const router = open()

    await unfold('Dilnoza')
    fireEvent.click(screen.getByRole('link', { name: 'Tarix' }))

    expect(await screen.findByText('history')).toBeInTheDocument()
    expect(router.state.location.state).toBe('employees')
  })

  it('searches and pages through the address bar', async () => {
    const calls = api({ [EMPLOYEES]: [200, pageOf([dilnoza], 60)] })
    const router = open('/admin/employees?q=dil&page=2')

    await screen.findByText('2 / 3')
    expect(calls.at(-1)?.path).toBe('/api/admin/employees?page=2&limit=24&query=dil')
    expect(screen.getByRole('searchbox')).toHaveValue('dil')
    fireEvent.click(screen.getByRole('button', { name: 'Keyingi' }))
    await waitFor(() => expect(router.state.location.search).toBe('?q=dil&page=3'))
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: ' bobur ' } })
    fireEvent.submit(screen.getByRole('search'))

    await waitFor(() => expect(router.state.location.search).toBe('?q=bobur'))
    await waitFor(() =>
      expect(calls.at(-1)?.path).toBe('/api/admin/employees?page=1&limit=24&query=bobur'),
    )
  })

  it('says so when nobody matches', async () => {
    api({ [EMPLOYEES]: [200, pageOf([])] })
    open('/admin/employees?q=nobody')

    expect(await screen.findByText('Xodim topilmadi.')).toBeInTheDocument()
  })

  it('is closed to an employee, who is not even asked about', async () => {
    const calls = api({})
    open('/admin/employees', employee)

    expect(await screen.findByText('workspace home')).toBeInTheDocument()
    expect(calls).toHaveLength(0)
  })
})

describe('EmployeesPage: a new employee', () => {
  it('is created with a reason, and the temporary password is shown once', async () => {
    const calls = api({
      [EMPLOYEES]: [
        [200, pageOf([])],
        [200, pageOf([bobur])],
      ],
      'POST /api/admin/employees': [201, { item: bobur, temporaryPassword: TEMPORARY_PASSWORD }],
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Xodim qo‘shish' }))
    const form = screen.getByRole('form', { name: 'Yangi xodim' })
    fireEvent.change(within(form).getByLabelText('Xodim ismi'), { target: { value: ' Bobur ' } })
    fireEvent.change(within(form).getByLabelText('Login'), { target: { value: 'Bobur.Ombor' } })
    review(form, 'Ishga qabul qilindi')
    fireEvent.submit(form)

    const notice = await screen.findByRole('region', { name: 'Vaqtinchalik parol' })
    expect(within(notice).getByRole('textbox')).toHaveValue(TEMPORARY_PASSWORD)
    expect(within(notice).getByText('Bobur uchun')).toBeInTheDocument()
    expect(screen.queryByRole('form', { name: 'Yangi xodim' })).toBeNull()
    expect(changes(calls)).toEqual([
      {
        method: 'POST',
        path: '/api/admin/employees',
        body: {
          displayName: 'Bobur',
          login: 'Bobur.Ombor',
          reason: 'Ishga qabul qilindi',
          confirmed: true,
        },
        csrf: CSRF,
      },
    ])
    fireEvent.click(within(notice).getByRole('button', { name: 'Yopish' }))
    expect(document.body.innerHTML).not.toContain(TEMPORARY_PASSWORD)
  })

  it('keeps the form open when the login is taken', async () => {
    api({
      [EMPLOYEES]: [200, pageOf([])],
      'POST /api/admin/employees': failure(409, 'ACCOUNT_CONFLICT'),
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Xodim qo‘shish' }))
    const form = screen.getByRole('form', { name: 'Yangi xodim' })
    fireEvent.change(within(form).getByLabelText('Xodim ismi'), { target: { value: 'Bobur' } })
    fireEvent.change(within(form).getByLabelText('Login'), { target: { value: 'dilnoza.kassa' } })
    review(form, 'Sabab')
    fireEvent.submit(form)

    expect(await within(form).findByRole('alert')).toHaveTextContent('Bu nom yoki login band.')
    expect(within(form).getByLabelText('Login')).toHaveValue('dilnoza.kassa')
  })
})

describe('EmployeesPage: changing an employee', () => {
  it('gives roles: only active ones are offered, the ones held are ticked', async () => {
    const calls = api({
      [EMPLOYEES]: [200, pageOf([dilnoza])],
      [ROLES]: [200, { items: [role(cashier), role(retired), role(picker)] }],
      [`PUT ${ONE}/roles`]: [200, { item: { ...dilnoza, version: 5, roles: [cashier, picker] } }],
    })
    open()

    await unfold('Dilnoza')
    fireEvent.click(screen.getByRole('button', { name: 'Rollar' }))
    const panel = await screen.findByRole('form', { name: 'Rollarni belgilash' })
    expect(await within(panel).findByLabelText('Terimchi')).toBeChecked()
    expect(within(panel).getByLabelText('Kassir')).not.toBeChecked()
    expect(within(panel).queryByLabelText('Eski rol')).toBeNull()
    expect(within(panel).getByText(/xodim tizimdan chiqariladi/)).toBeInTheDocument()
    fireEvent.click(within(panel).getByLabelText('Kassir'))
    review(panel, 'Kassaga ham chiqadi')
    fireEvent.submit(panel)

    await waitFor(() => expect(changes(calls)).toHaveLength(1))
    expect(changes(calls)[0]).toEqual({
      method: 'PUT',
      path: `${ONE}/roles`,
      body: {
        roleIds: [cashier.id, picker.id],
        expectedVersion: 4,
        reason: 'Kassaga ham chiqadi',
        confirmed: true,
      },
      csrf: CSRF,
    })
    await waitFor(() => expect(screen.queryByRole('form')).toBeNull())
  })

  it('says when there is no active role to give', async () => {
    api({ [EMPLOYEES]: [200, pageOf([bobur])], [ROLES]: [200, { items: [role(retired)] }] })
    open()

    await unfold('Bobur')
    fireEvent.click(screen.getByRole('button', { name: 'Rollar' }))

    expect(await screen.findByText('Faol rol yo‘q. Avval rol yarating.')).toBeInTheDocument()
  })

  it('renames an employee on the version it was showing', async () => {
    const calls = api({
      [EMPLOYEES]: [200, pageOf([dilnoza])],
      [`PATCH ${ONE}/profile`]: [
        200,
        { item: { ...dilnoza, displayName: 'Dilnoza Y.', version: 5 } },
      ],
    })
    open()

    await unfold('Dilnoza')
    fireEvent.click(screen.getByRole('button', { name: 'Ism va login' }))
    const panel = screen.getByRole('form', { name: 'Ism yoki loginni o‘zgartirish' })
    expect(within(panel).getByLabelText('Login')).toHaveValue('dilnoza.kassa')
    fireEvent.change(within(panel).getByLabelText('Xodim ismi'), {
      target: { value: 'Dilnoza Y.' },
    })
    review(panel, 'Familiyasi qo‘shildi')
    fireEvent.submit(panel)

    await waitFor(() => expect(changes(calls)).toHaveLength(1))
    expect(changes(calls)[0]).toMatchObject({
      method: 'PATCH',
      path: `${ONE}/profile`,
      body: {
        displayName: 'Dilnoza Y.',
        login: 'dilnoza.kassa',
        expectedVersion: 4,
        confirmed: true,
      },
    })
  })

  it('disables an enabled employee and enables a disabled one', async () => {
    const calls = api({
      [EMPLOYEES]: [200, pageOf([dilnoza, bobur])],
      [`PATCH ${ONE}/enabled`]: [200, { item: { ...dilnoza, enabled: false, version: 5 } }],
      [`PATCH /api/admin/employees/${bobur.id}/enabled`]: [
        200,
        { item: { ...bobur, enabled: true } },
      ],
    })
    open()

    await unfold('Dilnoza')
    fireEvent.click(screen.getByRole('button', { name: 'O‘chirish' }))
    let panel = screen.getByRole('form', { name: 'Xodimni o‘chirish' })
    expect(within(panel).getByText(/kira olmaydi/)).toBeInTheDocument()
    review(panel, 'Ta’tilda')
    fireEvent.submit(panel)
    await waitFor(() => expect(screen.queryByRole('form')).toBeNull())

    // Back from the change, the row still offers the rest of what can be done.
    expect(screen.getByRole('button', { name: 'Parolni tiklash' })).toBeInTheDocument()
    await unfold('Bobur')
    fireEvent.click(screen.getByRole('button', { name: 'Yoqish' }))
    panel = screen.getByRole('form', { name: 'Xodimni yoqish' })
    review(panel, 'Qaytdi')
    fireEvent.submit(panel)

    await waitFor(() => expect(changes(calls)).toHaveLength(2))
    expect(changes(calls).map((call) => [call.path, call.body])).toEqual([
      [
        `${ONE}/enabled`,
        { enabled: false, expectedVersion: 4, reason: 'Ta’tilda', confirmed: true },
      ],
      [
        `/api/admin/employees/${bobur.id}/enabled`,
        { enabled: true, expectedVersion: 4, reason: 'Qaytdi', confirmed: true },
      ],
    ])
  })

  it('resets a password and shows the temporary one once', async () => {
    const calls = api({
      [EMPLOYEES]: [200, pageOf([dilnoza])],
      [`POST ${ONE}/reset-password`]: [
        200,
        {
          item: { ...dilnoza, mustChangePassword: true, version: 5 },
          temporaryPassword: TEMPORARY_PASSWORD,
        },
      ],
    })
    open()

    await unfold('Dilnoza')
    fireEvent.click(screen.getByRole('button', { name: 'Parolni tiklash' }))
    const panel = screen.getByRole('form', { name: 'Parolni tiklash' })
    review(panel, 'Parolini unutdi')
    fireEvent.submit(panel)

    const notice = await screen.findByRole('region', { name: 'Vaqtinchalik parol' })
    expect(within(notice).getByRole('textbox')).toHaveValue(TEMPORARY_PASSWORD)
    expect(within(notice).getByText('Dilnoza uchun')).toBeInTheDocument()
    expect(changes(calls)[0]).toMatchObject({
      path: `${ONE}/reset-password`,
      body: { expectedVersion: 4, reason: 'Parolini unutdi', confirmed: true },
      csrf: CSRF,
    })
  })

  it('closes a panel filled in on an old version, says why and reads the list again', async () => {
    const calls = api({
      [EMPLOYEES]: [
        [200, pageOf([dilnoza])],
        [200, pageOf([{ ...dilnoza, enabled: false, version: 5 }])],
      ],
      [`PATCH ${ONE}/enabled`]: failure(409, 'RBAC_STALE'),
    })
    open()

    await unfold('Dilnoza')
    fireEvent.click(screen.getByRole('button', { name: 'O‘chirish' }))
    const panel = screen.getByRole('form', { name: 'Xodimni o‘chirish' })
    review(panel, 'Sabab')
    fireEvent.submit(panel)

    expect(await screen.findByRole('alert')).toHaveTextContent('Ma’lumot shu orada o‘zgardi.')
    expect(screen.queryByRole('form')).toBeNull()
    expect(await screen.findByRole('button', { name: 'Yoqish' })).toBeInTheDocument()
    expect(calls.filter((call) => call.method === 'GET')).toHaveLength(2)
  })

  it('keeps a panel open for a mistake that can be corrected in it', async () => {
    api({
      [EMPLOYEES]: [200, pageOf([dilnoza])],
      [`PATCH ${ONE}/profile`]: failure(409, 'ACCOUNT_CONFLICT'),
    })
    open()

    await unfold('Dilnoza')
    fireEvent.click(screen.getByRole('button', { name: 'Ism va login' }))
    const panel = screen.getByRole('form', { name: 'Ism yoki loginni o‘zgartirish' })
    fireEvent.change(within(panel).getByLabelText('Login'), { target: { value: 'bobur.ombor' } })
    review(panel, 'Sabab')
    fireEvent.submit(panel)

    expect(await within(panel).findByRole('alert')).toHaveTextContent('Bu nom yoki login band.')
    expect(within(panel).getByLabelText('Login')).toHaveValue('bobur.ombor')
  })

  it('changes nothing on "cancel", and a new panel starts empty', async () => {
    const calls = api({ [EMPLOYEES]: [200, pageOf([dilnoza])] })
    open()

    await unfold('Dilnoza')
    fireEvent.click(screen.getByRole('button', { name: 'O‘chirish' }))
    let panel = screen.getByRole('form', { name: 'Xodimni o‘chirish' })
    review(panel, 'Yozib qo‘yilgan sabab')
    fireEvent.click(within(panel).getByRole('button', { name: 'Bekor qilish' }))
    fireEvent.click(screen.getByRole('button', { name: 'Parolni tiklash' }))
    panel = screen.getByRole('form', { name: 'Parolni tiklash' })

    expect(within(panel).getByLabelText('O‘zgarish sababi')).toHaveValue('')
    expect(within(panel).getByLabelText('O‘zgarishni tasdiqlayman')).not.toBeChecked()
    expect(changes(calls)).toHaveLength(0)
  })
})
