import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Outlet, useLocation } from 'react-router-dom'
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
  user,
} from '../testing/workspace'
import type { Workspace } from '../workspace'
import { AccountsPage } from './AccountsPage'

const ACCOUNTS = 'GET /api/admin/accounts'
const aziz = user()
const wholesaler = user({
  id: '5c000000-0000-4000-8000-000000000002',
  phone: '+998935550011',
  displayName: 'Baraka savdo',
  wholesaleApproved: true,
})
const blocked = { ...employee, enabled: false, mustChangePassword: true }

/** Stands in for the page of a customer's prices: shows what the link brought along. */
function Prices() {
  return <p>prices {JSON.stringify(useLocation().state)}</p>
}

/** Stands in for the page of a customer's profile: shows what the link brought along. */
function Profile() {
  return <p>profile {JSON.stringify(useLocation().state)}</p>
}

/** The page inside a workspace, as the layout provides it. */
function open(path: string, signedIn = administrator) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { index: true, element: <p>workspace home</p> },
          { path: 'accounts', element: <AccountsPage /> },
          { path: 'accounts/:customerId/prices', element: <Prices /> },
          { path: 'accounts/:customerId/profile', element: <Profile /> },
        ],
      },
    ],
    path,
  )
}
const row = (name: string) => screen.getByRole('listitem', { name })
/** The closed row itself: the button that says who the account is and unfolds its changes. */
const summary = (name: string) => screen.getByRole('button', { name })
const unfold = async (name: string) => fireEvent.click(await screen.findByRole('button', { name }))
/** What an unfolded row offers, in order. */
const offered = (name: string) =>
  within(row(name))
    .getAllByRole('button')
    .filter((button) => button !== summary(name))
const lastList = (calls: Array<{ method: string; path: string }>) =>
  calls.filter((call) => call.method === 'GET').at(-1)?.path

afterEach(() => vi.unstubAllGlobals())

describe('AccountsPage: the list', () => {
  it('shows each account with what matters about it', async () => {
    api({ [ACCOUNTS]: [200, pageOf([aziz, wholesaler, blocked], 3)] })
    open('/admin/accounts')

    expect(await screen.findByText('Hisoblar: 3')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Boshqaruv' })).toHaveAttribute('href', '/admin')
    // A closed row says who it is and what matters about it, and nothing else.
    expect(summary('Aziz Karimov')).toHaveAccessibleDescription('+998901234567 Mijoz Chakana')
    expect(summary('Baraka savdo')).toHaveAccessibleDescription('+998935550011 Mijoz Ulgurji')
    expect(summary('Dilnoza')).toHaveAccessibleDescription(
      'dilnoza.kassa Xodim O‘chirilgan Vaqtinchalik parol',
    )
    expect(row('Dilnoza')).toHaveAttribute('data-muted', 'true')
    expect(row('Aziz Karimov')).toHaveAttribute('data-muted', 'false')
    expect(screen.getAllByRole('button', { expanded: false })).toHaveLength(3)
    expect(screen.queryByRole('button', { name: 'Parolni tiklash' })).toBeNull()
  })

  it('offers each account only the changes that make sense for it', async () => {
    api({ [ACCOUNTS]: [200, pageOf([aziz, wholesaler, blocked])] })
    open('/admin/accounts')

    await unfold('Aziz Karimov')
    expect(offered('Aziz Karimov').map((button) => button.textContent)).toEqual([
      'Ulgurji narx berish',
      'O‘chirish',
      'Parolni tiklash',
    ])
    await unfold('Baraka savdo')
    expect(offered('Baraka savdo').map((button) => button.textContent)).toEqual([
      'Ulgurji narxni olish',
      'O‘chirish',
      'Parolni tiklash',
    ])
    // What takes something away is told apart from what gives or restores.
    expect(offered('Baraka savdo').map((button) => button.dataset.danger)).toEqual([
      'true',
      'true',
      'false',
    ])
    await unfold('Dilnoza')
    expect(offered('Dilnoza').map((button) => button.textContent)).toEqual([
      'Yoqish',
      'Parolni tiklash',
    ])
    expect(offered('Dilnoza').map((button) => button.dataset.danger)).toEqual(['false', 'false'])
  })

  it('leads from a customer to the prices agreed with them, saying who they are and where the list was', async () => {
    api({ [ACCOUNTS]: [200, pageOf([wholesaler])] })
    open('/admin/accounts?q=Baraka&kind=customers')

    await unfold('Baraka savdo')
    const link = within(row('Baraka savdo')).getByRole('link', { name: 'Shaxsiy narxlar' })
    // The address names the customer's profile, not the account.
    expect(link).toHaveAttribute('href', `/admin/accounts/${wholesaler.customerId}/prices`)
    fireEvent.click(link)

    expect(
      await screen.findByText(
        'prices {"from":"?q=Baraka&kind=customers","name":"Baraka savdo","wholesale":true}',
      ),
    ).toBeInTheDocument()
  })

  it('leads from a customer to their profile, saying where the list was', async () => {
    api({ [ACCOUNTS]: [200, pageOf([wholesaler])] })
    open('/admin/accounts?q=Baraka')

    await unfold('Baraka savdo')
    const link = within(row('Baraka savdo')).getByRole('link', { name: 'Profil' })
    expect(link).toHaveAttribute('href', `/admin/accounts/${wholesaler.customerId}/profile`)
    fireEvent.click(link)

    // The profile is read from the API: the link carries only the way back.
    expect(await screen.findByText('profile {"from":"?q=Baraka"}')).toBeInTheDocument()
  })

  it('offers the profile and the prices only where there is a customer to have them', async () => {
    const noProfile = user({
      id: '5c000000-0000-4000-8000-000000000003',
      displayName: 'Profilsiz mijoz',
      customerId: null,
    })
    // An account of the staff that was once given a profile is still not a customer.
    const cashier = { ...employee, customerId: aziz.customerId }
    api({ [ACCOUNTS]: [200, pageOf([aziz, noProfile, cashier])] })
    open('/admin/accounts')

    await unfold('Aziz Karimov')
    // What leads elsewhere comes first, before what changes the account.
    expect(
      within(row('Aziz Karimov'))
        .getAllByRole('link')
        .map((link) => link.textContent),
    ).toEqual(['Profil', 'Shaxsiy narxlar'])
    expect(row('Aziz Karimov').querySelector('a, button[class*="rowAction"]')?.textContent).toBe(
      'Profil',
    )
    await unfold('Profilsiz mijoz')
    expect(within(row('Profilsiz mijoz')).queryAllByRole('link')).toEqual([])
    await unfold('Dilnoza')
    expect(within(row('Dilnoza')).queryAllByRole('link')).toEqual([])
  })

  it('keeps one account open at a time, and folds it on a second tap', async () => {
    api({ [ACCOUNTS]: [200, pageOf([aziz, wholesaler])] })
    open('/admin/accounts')

    await unfold('Aziz Karimov')
    expect(summary('Aziz Karimov')).toHaveAttribute('aria-expanded', 'true')
    const panel = document.getElementById(summary('Aziz Karimov').getAttribute('aria-controls')!)
    expect(panel).toContainElement(screen.getByRole('button', { name: 'Parolni tiklash' }))

    await unfold('Baraka savdo')
    expect(summary('Aziz Karimov')).toHaveAttribute('aria-expanded', 'false')
    expect(summary('Aziz Karimov')).not.toHaveAttribute('aria-controls')
    expect(offered('Aziz Karimov')).toHaveLength(0)
    expect(offered('Baraka savdo')).toHaveLength(3)

    await unfold('Baraka savdo')
    expect(screen.getAllByRole('button', { expanded: false })).toHaveLength(2)
    expect(screen.queryByRole('button', { name: 'Parolni tiklash' })).toBeNull()
  })

  it('drops a question that was open when the row is folded', async () => {
    const calls = api({ [ACCOUNTS]: [200, pageOf([aziz])] })
    open('/admin/accounts')

    await unfold('Aziz Karimov')
    fireEvent.click(screen.getByRole('button', { name: 'O‘chirish' }))
    expect(screen.getByText(/Hisob o‘chirilsinmi\?/)).toBeInTheDocument()
    await unfold('Aziz Karimov')
    await unfold('Aziz Karimov')

    expect(screen.queryByText(/Hisob o‘chirilsinmi\?/)).toBeNull()
    expect(screen.getByRole('button', { name: 'O‘chirish' })).toBeInTheDocument()
    expect(calls.filter((call) => call.method !== 'GET')).toHaveLength(0)
  })

  it('offers only the choices that fit who is listed', async () => {
    api({ [ACCOUNTS]: [200, pageOf([aziz])] })
    const router = open('/admin/accounts')

    await screen.findByText('Hisoblar: 1')
    // Everybody: nothing to choose yet.
    expect(screen.queryByLabelText('Mijoz turi')).toBeNull()
    expect(screen.queryByLabelText('Tartib')).toBeNull()

    await router.navigate('/admin/accounts?role=EMPLOYEE')
    expect(await screen.findByLabelText('Tartib')).toBeInTheDocument()
    expect(screen.queryByLabelText('Mijoz turi')).toBeNull()

    await router.navigate('/admin/accounts?role=CUSTOMER')
    expect(await screen.findByLabelText('Mijoz turi')).toBeInTheDocument()
    expect(screen.getByLabelText('Tartib')).toBeInTheDocument()
  })

  it('asks the API for what the address bar says', async () => {
    const calls = api({ [ACCOUNTS]: [200, pageOf([wholesaler])] })
    open('/admin/accounts?role=CUSTOMER&type=PERMANENT&sort=NAME&q=baraka&page=2')

    await screen.findByText('Hisoblar: 1')
    expect(lastList(calls)).toBe(
      '/api/admin/accounts?page=2&limit=24&role=CUSTOMER&customerType=PERMANENT&sort=NAME&query=baraka',
    )
    expect(screen.getByRole('radio', { name: 'Mijozlar' })).toBeChecked()
    expect(screen.getByLabelText('Mijoz turi')).toHaveValue('PERMANENT')
    expect(screen.getByLabelText('Tartib')).toHaveValue('NAME')
    expect(screen.getByRole('searchbox')).toHaveValue('baraka')
  })

  it('never asks for what the API would refuse', async () => {
    const calls = api({ [ACCOUNTS]: [200, pageOf([aziz])] })
    open('/admin/accounts?type=DEBT&sort=NAME&role=ADMIN&page=abc')

    await screen.findByText('Hisoblar: 1')
    expect(lastList(calls)).toBe('/api/admin/accounts?page=1&limit=24')
    expect(screen.queryByLabelText('Mijoz turi')).toBeNull()
    expect(screen.queryByLabelText('Tartib')).toBeNull()
  })

  it('narrows the list from the controls and starts again at the first page', async () => {
    const calls = api({ [ACCOUNTS]: [200, pageOf([aziz], 60)] })
    const router = open('/admin/accounts?page=3')

    await screen.findByText('Hisoblar: 60')
    fireEvent.click(screen.getByRole('radio', { name: 'Mijozlar' }))
    await waitFor(() => expect(router.state.location.search).toBe('?role=CUSTOMER'))
    fireEvent.change(await screen.findByLabelText('Mijoz turi'), { target: { value: 'DEBT' } })
    await waitFor(() => expect(router.state.location.search).toBe('?role=CUSTOMER&type=DEBT'))
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '  karimov ' } })
    fireEvent.submit(screen.getByRole('search'))

    await waitFor(() =>
      expect(lastList(calls)).toBe(
        '/api/admin/accounts?page=1&limit=24&role=CUSTOMER&customerType=DEBT&sort=NEWEST&query=karimov',
      ),
    )
    fireEvent.click(screen.getByRole('radio', { name: 'Hammasi' }))
    await waitFor(() => expect(router.state.location.search).toBe('?q=karimov'))
  })

  it('pages through a long list', async () => {
    const calls = api({ [ACCOUNTS]: [200, pageOf([aziz], 60)] })
    const router = open('/admin/accounts?page=2')

    await screen.findByText('2 / 3')
    fireEvent.click(screen.getByRole('button', { name: 'Keyingi' }))
    await waitFor(() => expect(router.state.location.search).toBe('?page=3'))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Keyingi' })).toBeDisabled())
    expect(lastList(calls)).toBe('/api/admin/accounts?page=3&limit=24')
    fireEvent.click(screen.getByRole('button', { name: 'Oldingi' }))
    await waitFor(() => expect(router.state.location.search).toBe('?page=2'))
    expect(await screen.findByText('2 / 3')).toBeInTheDocument()
  })

  it('says so when nothing matches, and offers another try when the list cannot be read', async () => {
    api({ [ACCOUNTS]: [[200, pageOf([])], failure(500, 'INTERNAL_ERROR')] })
    const router = open('/admin/accounts?q=nobody')

    expect(await screen.findByText('Bunday hisob topilmadi.')).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Sahifalar' })).toBeNull()
    await router.navigate('/admin/accounts?role=EMPLOYEE')
    expect(await screen.findByRole('button', { name: 'Qayta urinish' })).toBeInTheDocument()
  })

  it('is closed to an employee', async () => {
    const calls = api({})
    open('/admin/accounts', employee)

    expect(await screen.findByText('workspace home')).toBeInTheDocument()
    expect(calls).toHaveLength(0)
  })
})

describe('AccountsPage: changing an account', () => {
  it('asks before changing anything and changes nothing on "cancel"', async () => {
    const calls = api({ [ACCOUNTS]: [200, pageOf([aziz])] })
    open('/admin/accounts')

    await unfold('Aziz Karimov')
    fireEvent.click(screen.getByRole('button', { name: 'O‘chirish' }))

    expect(within(row('Aziz Karimov')).getByText(/Hisob o‘chirilsinmi\?/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'O‘chirish' })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Bekor qilish' }))

    expect(screen.getByRole('button', { name: 'O‘chirish' })).toBeInTheDocument()
    expect(calls.filter((call) => call.method !== 'GET')).toHaveLength(0)
  })

  it('grants wholesale prices, telling the API what this screen was showing', async () => {
    const calls = api({
      [ACCOUNTS]: [
        [200, pageOf([aziz])],
        [200, pageOf([{ ...aziz, wholesaleApproved: true }])],
      ],
      [`PATCH /api/admin/accounts/${aziz.id}/wholesale`]: [
        200,
        { account: { ...aziz, wholesaleApproved: true } },
      ],
    })
    open('/admin/accounts')

    await unfold('Aziz Karimov')
    fireEvent.click(screen.getByRole('button', { name: 'Ulgurji narx berish' }))
    fireEvent.click(screen.getByRole('button', { name: 'Tasdiqlash' }))

    expect(await screen.findByRole('button', { name: 'Ulgurji narxni olish' })).toBeInTheDocument()
    expect(calls.find((call) => call.method === 'PATCH')).toMatchObject({
      path: `/api/admin/accounts/${aziz.id}/wholesale`,
      body: { approved: true, expectedApproved: false },
      csrf: 'c'.repeat(43),
    })
  })

  it('withdraws wholesale prices the same way', async () => {
    const calls = api({
      [ACCOUNTS]: [200, pageOf([wholesaler])],
      [`PATCH /api/admin/accounts/${wholesaler.id}/wholesale`]: [200, { account: wholesaler }],
    })
    open('/admin/accounts')

    await unfold('Baraka savdo')
    fireEvent.click(screen.getByRole('button', { name: 'Ulgurji narxni olish' }))
    fireEvent.click(screen.getByRole('button', { name: 'Tasdiqlash' }))

    await waitFor(() =>
      expect(calls.find((call) => call.method === 'PATCH')?.body).toEqual({
        approved: false,
        expectedApproved: true,
      }),
    )
  })

  it('reads the list again and explains when someone else changed the account meanwhile', async () => {
    const calls = api({
      [ACCOUNTS]: [
        [200, pageOf([aziz])],
        [200, pageOf([{ ...aziz, wholesaleApproved: true }])],
      ],
      [`PATCH /api/admin/accounts/${aziz.id}/wholesale`]: failure(409, 'ACCOUNT_STALE'),
    })
    open('/admin/accounts')

    await unfold('Aziz Karimov')
    fireEvent.click(screen.getByRole('button', { name: 'Ulgurji narx berish' }))
    fireEvent.click(screen.getByRole('button', { name: 'Tasdiqlash' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Hisob shu orada o‘zgardi.')
    // The list now shows what is true, with the change that fits it.
    expect(await screen.findByRole('button', { name: 'Ulgurji narxni olish' })).toBeInTheDocument()
    expect(calls.filter((call) => call.method === 'GET')).toHaveLength(2)
  })

  it('still explains a refusal when the account has left the filtered list', async () => {
    api({
      [ACCOUNTS]: [
        [200, pageOf([aziz])],
        [200, pageOf([])],
      ],
      [`PATCH /api/admin/accounts/${aziz.id}/wholesale`]: failure(409, 'ACCOUNT_STALE'),
    })
    open('/admin/accounts?role=CUSTOMER&type=RETAIL')

    await unfold('Aziz Karimov')
    fireEvent.click(screen.getByRole('button', { name: 'Ulgurji narx berish' }))
    fireEvent.click(screen.getByRole('button', { name: 'Tasdiqlash' }))

    expect(await screen.findByText('Bunday hisob topilmadi.')).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent('Hisob shu orada o‘zgardi.')
  })

  it('disables and enables an account', async () => {
    const calls = api({
      [ACCOUNTS]: [
        [200, pageOf([aziz])],
        [200, pageOf([{ ...aziz, enabled: false }])],
        [200, pageOf([aziz])],
      ],
      [`PATCH /api/admin/accounts/${aziz.id}`]: [200, { account: aziz }],
    })
    open('/admin/accounts')

    await unfold('Aziz Karimov')
    fireEvent.click(screen.getByRole('button', { name: 'O‘chirish' }))
    fireEvent.click(screen.getByRole('button', { name: 'Tasdiqlash' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Yoqish' }))
    expect(screen.getByText(/Hisob yoqilsinmi\?/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Tasdiqlash' }))

    await screen.findByRole('button', { name: 'O‘chirish' })
    expect(calls.filter((call) => call.method === 'PATCH')).toEqual([
      {
        method: 'PATCH',
        path: `/api/admin/accounts/${aziz.id}`,
        body: { enabled: false },
        csrf: CSRF,
      },
      {
        method: 'PATCH',
        path: `/api/admin/accounts/${aziz.id}`,
        body: { enabled: true },
        csrf: CSRF,
      },
    ])
  })

  it('resets a password and shows the temporary one once', async () => {
    const calls = api({
      [ACCOUNTS]: [200, pageOf([aziz])],
      [`POST /api/admin/accounts/${aziz.id}/reset-password`]: [
        200,
        { account: { ...aziz, mustChangePassword: true }, temporaryPassword: TEMPORARY_PASSWORD },
      ],
    })
    open('/admin/accounts')

    await unfold('Aziz Karimov')
    fireEvent.click(screen.getByRole('button', { name: 'Parolni tiklash' }))
    fireEvent.click(screen.getByRole('button', { name: 'Tasdiqlash' }))

    const notice = await screen.findByRole('region', { name: 'Vaqtinchalik parol' })
    expect(within(notice).getByRole('textbox')).toHaveValue(TEMPORARY_PASSWORD)
    expect(within(notice).getByText('Aziz Karimov uchun')).toBeInTheDocument()
    expect(notice).toHaveFocus()
    expect(calls.find((call) => call.method === 'POST')).toMatchObject({
      path: `/api/admin/accounts/${aziz.id}/reset-password`,
      body: {},
      csrf: 'c'.repeat(43),
    })

    fireEvent.click(within(notice).getByRole('button', { name: 'Yopish' }))
    expect(screen.queryByDisplayValue(TEMPORARY_PASSWORD)).toBeNull()
    expect(document.body.innerHTML).not.toContain(TEMPORARY_PASSWORD)
  })
})

describe('AccountsPage: creating an account', () => {
  it('creates an employee by login and shows the temporary password', async () => {
    const created = { ...employee, mustChangePassword: true }
    const calls = api({
      [ACCOUNTS]: [
        [200, pageOf([aziz])],
        [200, pageOf([created, aziz])],
      ],
      'POST /api/admin/accounts': [
        201,
        { account: created, temporaryPassword: TEMPORARY_PASSWORD },
      ],
    })
    open('/admin/accounts')

    fireEvent.click(await screen.findByRole('button', { name: 'Hisob yaratish' }))
    const form = screen.getByRole('form', { name: 'Yangi hisob' })
    expect(within(form).getByRole('radio', { name: 'Xodim' })).toBeChecked()
    fireEvent.change(within(form).getByLabelText('Ism yoki do‘kon nomi'), {
      target: { value: '  Dilnoza ' },
    })
    fireEvent.change(within(form).getByLabelText('Login'), { target: { value: 'Dilnoza.Kassa' } })
    fireEvent.submit(form)

    const notice = await screen.findByRole('region', { name: 'Vaqtinchalik parol' })
    expect(within(notice).getByRole('textbox')).toHaveValue(TEMPORARY_PASSWORD)
    expect(within(notice).getByText('Dilnoza uchun')).toBeInTheDocument()
    expect(calls.find((call) => call.method === 'POST')).toMatchObject({
      path: '/api/admin/accounts',
      body: { role: 'EMPLOYEE', displayName: 'Dilnoza', login: 'Dilnoza.Kassa' },
      csrf: 'c'.repeat(43),
    })
    // The form closes and the list is read again with the new account in it.
    expect(screen.queryByRole('form', { name: 'Yangi hisob' })).toBeNull()
    expect(await screen.findByRole('listitem', { name: 'Dilnoza' })).toBeInTheDocument()
  })

  it('creates a customer by phone number', async () => {
    const calls = api({
      [ACCOUNTS]: [200, pageOf([])],
      'POST /api/admin/accounts': [
        201,
        {
          account: { ...wholesaler, mustChangePassword: true },
          temporaryPassword: TEMPORARY_PASSWORD,
        },
      ],
    })
    open('/admin/accounts')

    fireEvent.click(await screen.findByRole('button', { name: 'Hisob yaratish' }))
    const form = screen.getByRole('form', { name: 'Yangi hisob' })
    fireEvent.click(within(form).getByRole('radio', { name: 'Mijoz' }))
    expect(within(form).queryByLabelText('Login')).toBeNull()
    expect(within(form).getByText(/darhol ulgurji narxlarda/)).toBeInTheDocument()
    fireEvent.change(within(form).getByLabelText('Ism yoki do‘kon nomi'), {
      target: { value: 'Baraka savdo' },
    })
    fireEvent.change(within(form).getByLabelText('Telefon raqam'), {
      target: { value: '93 555 00 11' },
    })
    fireEvent.submit(form)

    await screen.findByRole('region', { name: 'Vaqtinchalik parol' })
    expect(calls.find((call) => call.method === 'POST')?.body).toEqual({
      role: 'CUSTOMER',
      displayName: 'Baraka savdo',
      phone: '93 555 00 11',
    })
  })

  it('keeps the form open and says why when the login is taken', async () => {
    api({
      [ACCOUNTS]: [200, pageOf([])],
      'POST /api/admin/accounts': failure(409, 'ACCOUNT_CONFLICT'),
    })
    open('/admin/accounts')

    fireEvent.click(await screen.findByRole('button', { name: 'Hisob yaratish' }))
    const form = screen.getByRole('form', { name: 'Yangi hisob' })
    fireEvent.change(within(form).getByLabelText('Ism yoki do‘kon nomi'), {
      target: { value: 'Dilnoza' },
    })
    fireEvent.change(within(form).getByLabelText('Login'), { target: { value: 'dilnoza.kassa' } })
    fireEvent.submit(form)

    expect(await within(form).findByRole('alert')).toHaveTextContent(
      'Bu login yoki telefon raqam bilan hisob bor.',
    )
    expect(within(form).getByLabelText('Login')).toHaveValue('dilnoza.kassa')
    expect(screen.queryByRole('region', { name: 'Vaqtinchalik parol' })).toBeNull()
  })

  it('closes without creating anything on "cancel"', async () => {
    const calls = api({ [ACCOUNTS]: [200, pageOf([])] })
    open('/admin/accounts')

    fireEvent.click(await screen.findByRole('button', { name: 'Hisob yaratish' }))
    fireEvent.click(
      within(screen.getByRole('form', { name: 'Yangi hisob' })).getByRole('button', {
        name: 'Bekor qilish',
      }),
    )

    expect(screen.queryByRole('form', { name: 'Yangi hisob' })).toBeNull()
    expect(screen.getByRole('button', { name: 'Hisob yaratish' })).toBeInTheDocument()
    expect(calls.filter((call) => call.method === 'POST')).toHaveLength(0)
  })
})
