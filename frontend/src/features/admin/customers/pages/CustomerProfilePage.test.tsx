import { fireEvent, screen, waitFor } from '@testing-library/react'
import { Outlet, useLocation } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { AccountsPage } from '../../pages/AccountsPage'
import {
  administrator,
  api,
  CSRF,
  employee,
  failure,
  pageOf,
  sessionOf,
  show,
  user,
} from '../../testing/workspace'
import type { Call } from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { CustomerProfilePage } from './CustomerProfilePage'

const CUSTOMER = '3d8c88ec-d781-46d5-9f2b-bf171ea1a14e'
const ADDRESS = `/api/admin/customers/${CUSTOMER}/profile`
const READ = `GET ${ADDRESS}`
const CHANGE = `PATCH ${ADDRESS}`
const ACCOUNTS = 'GET /api/admin/accounts'
const stored = {
  customerId: CUSTOMER,
  userId: '5c000000-0000-4000-8000-000000000001',
  displayName: 'Aziz Karimov',
  phone: '+998901234567',
  version: 3,
}
const renamed = { ...stored, displayName: 'Aziz Karimov savdo', version: 4 }
const moved = { ...stored, phone: '+998935550011', version: 4 }

/** Stands in for the pages this one leads to: shows where it was sent and with what. */
function Elsewhere({ name }: { name: string }) {
  const { search, state } = useLocation()
  return (
    <p>
      {name} {search} {JSON.stringify(state)}
    </p>
  )
}

function open(state: unknown = { from: '?q=Aziz' }, signedIn = administrator, id = CUSTOMER) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { index: true, element: <p>workspace home</p> },
          { path: 'accounts', element: <Elsewhere name="accounts" /> },
          { path: 'accounts/:customerId/profile', element: <CustomerProfilePage /> },
          { path: 'accounts/:customerId/prices', element: <Elsewhere name="prices" /> },
        ],
      },
    ],
    // The state rides along the way a link's does.
    { pathname: `/admin/accounts/${id}/profile`, state } as unknown as string,
  )
}
const changes = (calls: Call[]) => calls.filter((call) => call.method !== 'GET')
const type = (field: HTMLElement, value: string) => fireEvent.change(field, { target: { value } })
const name = () => screen.findByLabelText('Ism yoki do‘kon nomi')
const phone = () => screen.getByLabelText('Telefon raqami')
const saving = () => screen.getByRole('button', { name: 'Saqlash' })
/** Fills in why and ticks the confirmation, then saves. */
function save(reason = 'Mijoz so‘radi') {
  type(screen.getByLabelText('O‘zgarish sababi'), reason)
  const confirm = screen.getByRole('checkbox', { name: 'O‘zgarishni tasdiqlayman' })
  if (!(confirm as HTMLInputElement).checked) fireEvent.click(confirm)
  fireEvent.click(saving())
}

afterEach(() => vi.unstubAllGlobals())

describe('CustomerProfilePage: reading', () => {
  it('shows the name and the phone number, spaced for reading, and where they lead', async () => {
    const calls = api({ [READ]: [200, { item: stored }] })
    open()

    expect(await name()).toHaveValue('Aziz Karimov')
    expect(phone()).toHaveValue('+998 90 123 45 67')
    expect(phone()).toHaveAccessibleDescription('Mijoz tizimga shu raqam bilan kiradi.')
    expect(screen.getByRole('heading', { level: 1, name: 'Mijoz profili' })).toBeInTheDocument()
    // Back, and giving up, lead to the list of accounts as it was left.
    expect(screen.getByRole('link', { name: 'Hisoblar' })).toHaveAttribute(
      'href',
      '/admin/accounts?q=Aziz',
    )
    expect(screen.getByRole('link', { name: 'Bekor qilish' })).toHaveAttribute(
      'href',
      '/admin/accounts?q=Aziz',
    )
    // Nothing is changed yet: there is nothing to save, and the page says how to begin.
    expect(saving()).toBeDisabled()
    expect(screen.getByText('Saqlash uchun ism yoki raqamni o‘zgartiring.')).toBeInTheDocument()
    expect(screen.queryByText(/barcha qurilmalardan chiqariladi/)).toBeNull()
    expect(calls.map((call) => `${call.method} ${call.path}`)).toEqual([READ])
  })

  it('leads on to the prices agreed with the customer, keeping the way back', async () => {
    api({ [READ]: [200, { item: stored }] })
    open()

    fireEvent.click(await screen.findByRole('link', { name: 'Shaxsiy narxlar' }))

    expect(await screen.findByText('prices {"from":"?q=Aziz"}')).toBeInTheDocument()
  })

  it.each([[null], [{ from: 'page=2' }], [{ from: 7 }]])(
    'leads back to the whole list when the link said %j',
    async (state) => {
      api({ [READ]: [200, { item: stored }] })
      open(state)

      await name()
      expect(screen.getByRole('link', { name: 'Hisoblar' })).toHaveAttribute(
        'href',
        '/admin/accounts',
      )
    },
  )

  it('sends away someone who is not the administrator, and an address that names no customer', () => {
    const calls = api({})
    open(null, employee)
    expect(screen.getByText('workspace home')).toBeInTheDocument()
    open(null, administrator, 'not-a-customer')
    expect(screen.getAllByText('workspace home')).toHaveLength(2)
    expect(calls).toEqual([])
  })

  it('says so when there is no such customer', async () => {
    api({ [READ]: failure(404, 'NOT_FOUND') })
    open()

    expect(await screen.findByRole('alert')).toHaveTextContent('Bunday mijoz topilmadi.')
    expect(screen.queryByRole('form')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Qayta urinish' })).toBeNull()
  })

  it('offers to ask again when the profile could not be read', async () => {
    api({ [READ]: [failure(500, 'INTERNAL_ERROR'), [200, { item: stored }]] })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Qayta urinish' }))
    expect(await name()).toHaveValue('Aziz Karimov')
  })
})

describe('CustomerProfilePage: a new name', () => {
  it('is saved on the version that was read, with the reason, and the customer stays signed in', async () => {
    const calls = api({
      [READ]: [200, { item: stored }],
      [CHANGE]: [200, { item: renamed }],
    })
    open()

    type(await name(), '  Aziz Karimov savdo ')
    expect(saving()).toBeEnabled()
    expect(screen.queryByText('Saqlash uchun ism yoki raqamni o‘zgartiring.')).toBeNull()
    // The number is the same: nothing about signing out.
    expect(screen.queryByText(/barcha qurilmalardan chiqariladi/)).toBeNull()
    save('  Do‘kon nomi o‘zgardi ')

    expect(await screen.findByRole('status')).toHaveTextContent('Profil saqlandi.')
    expect(screen.getByRole('status')).not.toHaveTextContent('chiqarildi')
    expect(changes(calls)).toEqual([
      {
        method: 'PATCH',
        path: ADDRESS,
        body: {
          expectedVersion: 3,
          displayName: 'Aziz Karimov savdo',
          phone: '+998901234567',
          reason: 'Do‘kon nomi o‘zgardi',
          confirmed: true,
        },
        csrf: CSRF,
      },
    ])
    // The form starts over from what is stored now, without asking the API again.
    expect(await name()).toHaveValue('Aziz Karimov savdo')
    expect(screen.getByLabelText('O‘zgarish sababi')).toHaveValue('')
    expect(screen.getByRole('checkbox', { name: 'O‘zgarishni tasdiqlayman' })).not.toBeChecked()
    expect(saving()).toBeDisabled()
    expect(calls.filter((call) => call.method === 'GET' && call.path === ADDRESS)).toHaveLength(1)
  })

  it('is not sent while it is only the same name with space around it', async () => {
    const calls = api({ [READ]: [200, { item: stored }] })
    open()

    type(await name(), '  Aziz Karimov  ')
    expect(saving()).toBeDisabled()
    type(phone(), '(90) 123-45-67')
    expect(saving()).toBeDisabled()
    expect(changes(calls)).toEqual([])
  })

  it('must be a name', async () => {
    const calls = api({ [READ]: [200, { item: stored }] })
    open()

    type(await name(), '   ')
    save()

    expect(screen.getByText('Ismni yozing.')).toBeInTheDocument()
    expect(await name()).toBeInvalid()
    expect(await name()).toHaveAccessibleDescription('Ismni yozing.')
    expect(changes(calls)).toEqual([])
    // Typing takes the complaint away.
    type(await name(), 'A')
    expect(screen.queryByText('Ismni yozing.')).toBeNull()
  })
})

describe('CustomerProfilePage: a new phone number', () => {
  it('warns that the customer will be signed out, sends the number in its stored form and says what happened', async () => {
    const calls = api({
      [READ]: [200, { item: stored }],
      [CHANGE]: [200, { item: moved }],
    })
    open()

    await name()
    type(phone(), '93 555-00-11')
    expect(
      screen.getByText(
        'Raqam o‘zgarsa, mijoz barcha qurilmalardan chiqariladi va yangi raqam bilan kiradi. Paroli o‘zgarmaydi.',
      ),
    ).toBeInTheDocument()
    save()

    expect(await screen.findByRole('status')).toHaveTextContent(
      'Profil saqlandi. Mijoz barcha qurilmalardan chiqarildi.',
    )
    expect(changes(calls).map((call) => call.body)).toEqual([
      {
        expectedVersion: 3,
        displayName: 'Aziz Karimov',
        phone: '+998935550011',
        reason: 'Mijoz so‘radi',
        confirmed: true,
      },
    ])
    expect(phone()).toHaveValue('+998 93 555 00 11')
    expect(screen.queryByText(/barcha qurilmalardan chiqariladi/)).toBeNull()
  })

  it('must be a phone number of Uzbekistan, said before anything is sent', async () => {
    const calls = api({ [READ]: [200, { item: stored }] })
    open()

    await name()
    type(phone(), '12345')
    // What cannot be read is no number to warn about yet; saving says what is wrong with it.
    expect(screen.queryByText(/barcha qurilmalardan chiqariladi/)).toBeNull()
    expect(saving()).toBeEnabled()
    save()

    expect(screen.getByRole('alert')).toHaveTextContent(
      'O‘zbekiston raqamini yozing: to‘qqizta raqam, masalan 90 123 45 67.',
    )
    expect(phone()).toBeInvalid()
    expect(phone()).toHaveAccessibleDescription(
      'Mijoz tizimga shu raqam bilan kiradi. O‘zbekiston raqamini yozing: to‘qqizta raqam, masalan 90 123 45 67.',
    )
    expect(changes(calls)).toEqual([])
    type(phone(), '93 555 00 11')
    expect(screen.queryByRole('alert')).toBeNull()
    expect(phone()).toBeValid()
  })

  it.each([
    ['ACCOUNT_CONFLICT', 409, 'Bu raqam boshqa hisobga biriktirilgan.'],
    ['INVALID_PHONE', 400, 'O‘zbekiston raqamini yozing: to‘qqizta raqam, masalan 90 123 45 67.'],
  ])('says beside the number why the API refused it (%s)', async (code, status, said) => {
    api({ [READ]: [200, { item: stored }], [CHANGE]: failure(status, code) })
    open()

    await name()
    type(phone(), '93 555 00 11')
    save()

    expect(await screen.findByRole('alert')).toHaveTextContent(said)
    expect(screen.getByRole('alert')).toHaveAttribute('id', 'profile-phone-problem')
    expect(phone()).toBeInvalid()
    // What was typed is kept, with the reason; a new number takes the refusal away.
    expect(phone()).toHaveValue('93 555 00 11')
    expect(screen.getByLabelText('O‘zgarish sababi')).toHaveValue('Mijoz so‘radi')
    expect(screen.queryByRole('status')).toBeNull()
    type(phone(), '93 555 00 12')
    await waitFor(() => expect(screen.queryByRole('alert')).toBeNull())
    expect(phone()).toBeValid()
  })
})

describe('CustomerProfilePage: a refused change', () => {
  it('shows the profile as it is now when it changed meanwhile', async () => {
    const calls = api({
      [READ]: [
        [200, { item: stored }],
        [200, { item: renamed }],
      ],
      [CHANGE]: failure(409, 'CUSTOMER_PROFILE_STALE'),
    })
    open()

    type(await name(), 'Baraka')
    save()

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Profil saqlanmadi: u orada o‘zgargan bo‘lishi mumkin. Hozirgi holati ko‘rsatildi; qarab, qaytadan urinib ko‘ring.',
    )
    // Read again: the form starts over from the profile someone else saved.
    await waitFor(async () => expect(await name()).toHaveValue('Aziz Karimov savdo'))
    expect(calls.filter((call) => call.method === 'GET')).toHaveLength(2)
    expect(screen.queryByRole('status')).toBeNull()

    // The next attempt is made on the version that was read again.
    type(await name(), 'Baraka')
    save()
    await waitFor(() => expect(changes(calls)).toHaveLength(2))
    expect(
      changes(calls).map((call) => (call.body as { expectedVersion: number }).expectedVersion),
    ).toEqual([3, 4])
  })

  it.each([
    ['CUSTOMER_PROFILE_UNCHANGED', 409, 'Ism ham, raqam ham o‘zgarmagan.'],
    [
      'CUSTOMER_PROFILE_LIMIT',
      409,
      'Bu profilni bu yerdan boshqa o‘zgartirib bo‘lmaydi. Tizim mas’uliga murojaat qiling.',
    ],
    [
      'CUSTOMER_CREDENTIAL_LIMIT',
      409,
      'Bu profilni bu yerdan boshqa o‘zgartirib bo‘lmaydi. Tizim mas’uliga murojaat qiling.',
    ],
    ['NOT_FOUND', 404, 'Bunday mijoz topilmadi.'],
    ['FORBIDDEN', 403, 'Bu bo‘lim faqat administrator uchun.'],
  ])('says why, under the form, and keeps what was typed (%s)', async (code, status, said) => {
    api({ [READ]: [200, { item: stored }], [CHANGE]: failure(status, code) })
    open()

    type(await name(), 'Baraka')
    save()

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent(said)
    expect(alert).not.toHaveAttribute('id', 'profile-phone-problem')
    expect(phone()).toBeValid()
    expect(await name()).toHaveValue('Baraka')
    // Typing in the name takes the refusal away.
    type(await name(), 'Baraka savdo')
    await waitFor(() => expect(screen.queryByRole('alert')).toBeNull())
  })

  it('cannot be sent twice while it is on its way', async () => {
    api({
      [READ]: [200, { item: stored }],
    })
    const answered = fetch
    let finish: (response: Response) => void = () => undefined
    const sent = vi.fn<typeof fetch>((input, init) =>
      init?.method === 'PATCH'
        ? new Promise<Response>((resolve) => (finish = resolve))
        : answered(input, init),
    )
    vi.stubGlobal('fetch', sent)
    open()

    type(await name(), 'Baraka')
    save()

    expect(await screen.findByRole('button', { name: 'Kutib turing…' })).toBeDisabled()
    await waitFor(() =>
      expect(sent.mock.calls.some(([, init]) => init?.method === 'PATCH')).toBe(true),
    )
    finish(new Response(JSON.stringify({ item: renamed }), { status: 200 }))
    expect(await screen.findByRole('status')).toBeInTheDocument()
    expect(sent.mock.calls.filter(([, init]) => init?.method === 'PATCH')).toHaveLength(1)
  })

  it('forgets what was said about the last save when the next one begins', async () => {
    api({
      [READ]: [200, { item: stored }],
      [CHANGE]: [[200, { item: renamed }], failure(409, 'CUSTOMER_PROFILE_UNCHANGED')],
    })
    open()

    type(await name(), 'Aziz Karimov savdo')
    save()
    expect(await screen.findByRole('status')).toBeInTheDocument()

    type(await name(), 'Yana boshqa')
    save()
    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.queryByRole('status')).toBeNull()
  })
})

describe('CustomerProfilePage: beside the list of accounts', () => {
  it('has the list read again after a save, because the list shows the name too', async () => {
    const calls = api({
      [ACCOUNTS]: [
        [200, pageOf([user()])],
        [200, pageOf([user({ displayName: 'Aziz Karimov savdo' })])],
      ],
      [READ]: [200, { item: stored }],
      [CHANGE]: [200, { item: renamed }],
    })
    const workspace: Workspace = { session: sessionOf(administrator) as Workspace['session'] }
    show(
      [
        {
          path: '/admin',
          element: <Outlet context={workspace} />,
          children: [
            { path: 'accounts', element: <AccountsPage /> },
            { path: 'accounts/:customerId/profile', element: <CustomerProfilePage /> },
          ],
        },
      ],
      '/admin/accounts',
    )

    fireEvent.click(await screen.findByRole('button', { name: 'Aziz Karimov' }))
    fireEvent.click(screen.getByRole('link', { name: 'Profil' }))
    type(await name(), 'Aziz Karimov savdo')
    save()
    await screen.findByRole('status')
    fireEvent.click(screen.getByRole('link', { name: 'Hisoblar' }))

    // Back in the list a moment later: it is not the list as it was read before the change.
    expect(await screen.findByRole('button', { name: 'Aziz Karimov savdo' })).toBeInTheDocument()
    expect(calls.filter((call) => call.path.startsWith('/api/admin/accounts'))).toHaveLength(2)
  })
})
