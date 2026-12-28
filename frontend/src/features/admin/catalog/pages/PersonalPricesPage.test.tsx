import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Outlet, useLocation } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  administrator,
  api as standIn,
  CSRF,
  employee,
  failure,
  pageOf,
  sessionOf,
  show,
} from '../../testing/workspace'
import type { Call } from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { bar, wafers } from '../testing'
import { PersonalPricesPage } from './PersonalPricesPage'

const CUSTOMER = '3d8c88ec-d781-46d5-9f2b-bf171ea1a14e'
const PRICES = `/api/admin/customers/${CUSTOMER}/price-overrides`
const LIST = `GET ${PRICES}`
const PRODUCTS = 'GET /api/admin/products'
const product = (item: { id: string }) => `GET /api/admin/products/${item.id}`
const priceOf = (item: { id: string }, unit: string) => `${PRICES}/${item.id}/${unit}`

/** 15 000 so'm a block of the bar: under its wholesale 15 500. */
const forBlock = {
  id: '9e000000-0000-4000-8000-000000000001',
  customerId: CUSTOMER,
  productId: bar.id,
  unit: 'BLOCK',
  priceUzs: '15000',
  version: 3,
}
const forBox = {
  id: '9e000000-0000-4000-8000-000000000002',
  customerId: CUSTOMER,
  productId: wafers.id,
  unit: 'BOX',
  priceUzs: '14000',
  version: 1,
}
const both = {
  [product(bar)]: [200, { item: bar }],
  [product(wafers)]: [200, { item: wafers }],
} as const
const PROFILE = `GET /api/admin/customers/${CUSTOMER}/profile`
/** The customer as the profile has them now: renamed since the list of accounts was read. */
const profile = {
  customerId: CUSTOMER,
  userId: '5c000000-0000-4000-8000-000000000001',
  displayName: 'Aziz Karimov savdo',
  phone: '+998901234567',
  version: 2,
}
/** What the list of accounts hands over with its link: where it was, and the customer as it knew them. */
const fromTheList = { from: '?q=Aziz&page=2', name: 'Aziz Karimov', wholesale: true }

/** The stand-in API with the customer's profile, unless a test answers that itself. */
const api = (routes: Parameters<typeof standIn>[0]) =>
  standIn({ [PROFILE]: [200, { item: profile }], ...routes })

/** Where the administrator was sent, with what the page said on the way. */
function Accounts() {
  const { search } = useLocation()
  return <p>accounts {search}</p>
}

function open(state: unknown = fromTheList, signedIn = administrator, customerId = CUSTOMER) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { index: true, element: <p>workspace home</p> },
          { path: 'accounts', element: <Accounts /> },
          { path: 'accounts/:customerId/prices', element: <PersonalPricesPage /> },
        ],
      },
    ],
    // The state rides along the way a link's does.
    { pathname: `/admin/accounts/${customerId}/prices`, state } as unknown as string,
  )
}
const changes = (calls: Call[]) => calls.filter((call) => call.method !== 'GET')
const row = (name: string) => screen.getByRole('listitem', { name })
const summary = (name: string) => screen.getByRole('button', { name })
const unfold = async (name: string) => fireEvent.click(await screen.findByRole('button', { name }))
const type = (field: HTMLElement, value: string) => fireEvent.change(field, { target: { value } })
const amount = () => screen.getByLabelText('Kelishilgan narx, so‘m')
const save = () => fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))
/** Finds a product by what was typed and chooses it for a new price. */
async function choose(typed: string, name: string) {
  fireEvent.click(await screen.findByRole('button', { name: 'Narx qo‘shish' }))
  type(screen.getByRole('searchbox', { name: 'Mahsulot nomi yoki SKU' }), typed)
  fireEvent.click(screen.getByRole('button', { name: 'Qidirish' }))
  fireEvent.click(await screen.findByRole('button', { name }))
}

afterEach(() => vi.unstubAllGlobals())

describe('PersonalPricesPage: the list', () => {
  it('shows what is agreed, for which package, beside the listed price', async () => {
    const calls = api({ [LIST]: [200, { items: [forBlock, forBox] }], ...both })
    open()

    expect(await screen.findByRole('listitem', { name: 'Batonchik' })).toBeInTheDocument()
    expect(summary('Batonchik')).toHaveAccessibleDescription(
      'blok 15 000 so‘m Ulgurji narx: 15 500 so‘m',
    )
    await waitFor(() =>
      expect(summary('Vafli')).toHaveAccessibleDescription(
        'quti 14 000 so‘m Ulgurji narx: 15 000 so‘m',
      ),
    )
    expect(screen.getByText('Kelishilgan narxlar: 2')).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 1, name: 'Shaxsiy narxlar' })).toBeInTheDocument()
    // Who the prices are for is read from the profile, not taken from the link.
    expect(await screen.findByText('Aziz Karimov savdo')).toBeInTheDocument()
    expect(screen.queryByText('Aziz Karimov')).toBeNull()
    // The customer is approved for wholesale prices: nothing to warn about.
    expect(screen.queryByText(/hali ulgurji narx berilmagan/)).toBeNull()
    // Back leads to the list of accounts as it was left.
    expect(screen.getByRole('link', { name: 'Hisoblar' })).toHaveAttribute(
      'href',
      '/admin/accounts?q=Aziz&page=2',
    )
    // Nothing is offered until a row is unfolded.
    expect(screen.queryByRole('button', { name: 'Narxni o‘zgartirish' })).toBeNull()
    expect(calls.map((call) => call.path).sort()).toEqual(
      [
        PRICES,
        `/api/admin/customers/${CUSTOMER}/profile`,
        `/api/admin/products/${bar.id}`,
        `/api/admin/products/${wafers.id}`,
      ].sort(),
    )
  })

  it('warns that the prices do not count yet for a customer without wholesale prices', async () => {
    api({ [LIST]: [200, { items: [] }] })
    open({ ...fromTheList, wholesale: false })

    expect(await screen.findByText('Bu mijoz bilan hali narx kelishilmagan.')).toBeInTheDocument()
    expect(screen.getByText('Kelishilgan narxlar: 0')).toBeInTheDocument()
    expect(
      screen.getByText(
        'Bu mijozga hali ulgurji narx berilmagan: kelishilgan narxlar hozircha amal qilmaydi.',
      ),
    ).toBeInTheDocument()
  })

  it.each([
    ['nothing', null],
    ['a name alone', { name: 'Aziz Karimov' }],
    ['no name', { name: '', wholesale: true }],
    ['something else', { name: 7, wholesale: 'no' }],
  ])('names the customer from the profile when the link said %s', async (_, state) => {
    api({ [LIST]: [200, { items: [forBox] }], ...both })
    open(state)

    expect(await screen.findByRole('listitem', { name: 'Vafli' })).toBeInTheDocument()
    expect(await screen.findByText('Aziz Karimov savdo')).toBeInTheDocument()
    // Only the list of accounts knows whether the customer has wholesale prices.
    expect(screen.queryByText(/hali ulgurji narx berilmagan/)).toBeNull()
    expect(screen.getByRole('link', { name: 'Hisoblar' })).toHaveAttribute(
      'href',
      '/admin/accounts',
    )
  })

  it('shows the name the link brought until the profile is read, and instead of it if it cannot be', async () => {
    api({ [LIST]: [200, { items: [] }], [PROFILE]: failure(500, 'INTERNAL_ERROR') })
    open()

    expect(await screen.findByText('Kelishilgan narxlar: 0')).toBeInTheDocument()
    expect(screen.getByText('Aziz Karimov')).toBeInTheDocument()
    // The prices are what the page is for: they are shown, and nothing is said about the name.
    expect(screen.queryByRole('alert')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Qayta urinish' })).toBeNull()
  })

  it('shows the prices without a name when neither the link nor the profile gives one', async () => {
    api({ [LIST]: [200, { items: [] }], [PROFILE]: failure(500, 'INTERNAL_ERROR') })
    open(null)

    expect(await screen.findByText('Kelishilgan narxlar: 0')).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 1 }).parentElement?.textContent).toBe(
      'Shaxsiy narxlar',
    )
  })

  it('sends away someone who is not the administrator, and an address that names no customer', () => {
    const calls = api({})
    open(fromTheList, employee)
    expect(screen.getByText('workspace home')).toBeInTheDocument()
    open(fromTheList, administrator, 'not-a-customer')
    expect(screen.getAllByText('workspace home')).toHaveLength(2)
    expect(calls).toEqual([])
  })

  it('says so when there is no such customer', async () => {
    api({ [LIST]: failure(404, 'NOT_FOUND'), [PROFILE]: failure(404, 'NOT_FOUND') })
    open()

    expect(await screen.findByRole('alert')).toHaveTextContent('Bunday mijoz topilmadi.')
    expect(screen.queryByRole('button', { name: 'Narx qo‘shish' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Qayta urinish' })).toBeNull()
  })

  it('offers to ask again when the list could not be read', async () => {
    const calls = api({ [LIST]: [failure(500, 'INTERNAL_ERROR'), [200, { items: [] }]] })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Qayta urinish' }))
    expect(await screen.findByText('Kelishilgan narxlar: 0')).toBeInTheDocument()
    expect(calls.filter((call) => call.path === PRICES)).toHaveLength(2)
  })

  it('asks again by itself when the catalog was busy', async () => {
    const calls = api({ [LIST]: [failure(409, 'CATALOG_BUSY'), [200, { items: [] }]] })
    open()

    expect(await screen.findByText('Kelishilgan narxlar: 0')).toBeInTheDocument()
    expect(calls.filter((call) => call.path === PRICES)).toHaveLength(2)
  })

  it('shows twenty prices at a time', async () => {
    const many = Array.from({ length: 45 }, (_, index) => ({
      ...forBox,
      id: `9e000000-0000-4000-8000-${String(index + 100).padStart(12, '0')}`,
    }))
    api({ [LIST]: [200, { items: many }], ...both })
    open()

    await waitFor(() => expect(screen.getAllByRole('listitem')).toHaveLength(20))
    expect(screen.getByText('Kelishilgan narxlar: 45')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Yana 20 ta narxni ko‘rsatish' }))
    expect(screen.getAllByRole('listitem')).toHaveLength(40)
    fireEvent.click(screen.getByRole('button', { name: 'Yana 5 ta narxni ko‘rsatish' }))
    expect(screen.getAllByRole('listitem')).toHaveLength(45)
    expect(screen.queryByRole('button', { name: /ta narxni ko‘rsatish/ })).toBeNull()
  })

  it('offers no more when the first twenty are all there is', async () => {
    const twenty = Array.from({ length: 20 }, (_, index) => ({
      ...forBox,
      id: `9e000000-0000-4000-8000-${String(index + 100).padStart(12, '0')}`,
    }))
    api({ [LIST]: [200, { items: twenty }], ...both })
    open()

    await waitFor(() => expect(screen.getAllByRole('listitem')).toHaveLength(20))
    expect(screen.queryByRole('button', { name: /ta narxni ko‘rsatish/ })).toBeNull()
  })

  it('names a price whose product cannot be read, and lets it only be withdrawn', async () => {
    api({
      [LIST]: [200, { items: [forBlock, forBox] }],
      [product(bar)]: failure(404, 'NOT_FOUND'),
      [product(wafers)]: failure(500, 'INTERNAL_ERROR'),
    })
    open()

    await unfold('Mahsulot topilmadi')
    const gone = row('Mahsulot topilmadi')
    expect(within(gone).queryByRole('button', { name: 'Narxni o‘zgartirish' })).toBeNull()
    expect(within(gone).getByRole('button', { name: 'Olib tashlash' })).toBeInTheDocument()
    expect(summary('Mahsulot topilmadi')).toHaveAccessibleDescription('blok 15 000 so‘m')
    expect(await screen.findByRole('button', { name: 'Mahsulotni o‘qib bo‘lmadi' })).toBeVisible()
  })

  it('opens one row at a time, and folding a row ends what was begun in it', async () => {
    const calls = api({ [LIST]: [200, { items: [forBlock, forBox] }], ...both })
    open()

    await unfold('Batonchik')
    fireEvent.click(screen.getByRole('button', { name: 'Olib tashlash' }))
    expect(screen.getByText(/olib tashlansinmi/)).toBeInTheDocument()
    await unfold('Vafli')
    expect(summary('Batonchik')).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByText(/olib tashlansinmi/)).toBeNull()
    await unfold('Batonchik')
    // The row is back at what it offers, not at the question it was folded with.
    expect(
      within(row('Batonchik')).getByRole('button', { name: 'Narxni o‘zgartirish' }),
    ).toBeVisible()
    expect(summary('Vafli')).toHaveAttribute('aria-expanded', 'false')
    await unfold('Batonchik')
    expect(screen.queryByRole('button', { name: 'Narxni o‘zgartirish' })).toBeNull()
    // The form for a new price and an open row do not share the page.
    await unfold('Vafli')
    fireEvent.click(screen.getByRole('button', { name: 'Narx qo‘shish' }))
    expect(summary('Vafli')).toHaveAttribute('aria-expanded', 'false')
    expect(screen.getByRole('heading', { name: 'Yangi narx' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Narx qo‘shish' })).toBeNull()
    await unfold('Vafli')
    expect(screen.queryByRole('heading', { name: 'Yangi narx' })).toBeNull()
    expect(changes(calls)).toEqual([])
  })
})

describe('PersonalPricesPage: a new price', () => {
  it('finds the product, offers its packages and agrees the price', async () => {
    const calls = api({
      [LIST]: [
        [200, { items: [] }],
        [200, { items: [forBlock] }],
      ],
      [PRODUCTS]: [200, pageOf([wafers, bar])],
      [product(bar)]: [200, { item: bar }],
      [`PUT ${priceOf(bar, 'BLOCK')}`]: [200, { item: forBlock }],
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Narx qo‘shish' }))
    type(screen.getByRole('searchbox', { name: 'Mahsulot nomi yoki SKU' }), ' baton ')
    fireEvent.click(screen.getByRole('button', { name: 'Qidirish' }))
    const found = await screen.findByRole('button', { name: 'Batonchik CH-001' })
    expect(calls.at(-1)?.path).toBe('/api/admin/products?page=1&limit=24&query=baton')
    // Everything that was found is shown: there is nothing more to say.
    expect(screen.queryByText(/ta mahsulot topildi/)).toBeNull()
    fireEvent.click(found)
    // Only the packages a type-A product has a price of its own for; the box first.
    const packages = screen.getAllByRole('radio')
    expect(packages.map((option) => (option as HTMLInputElement).value)).toEqual(['BOX', 'BLOCK'])
    expect(screen.getByRole('radio', { name: 'quti' })).toBeChecked()
    expect(screen.getByText('Ulgurji narx: 180 000 so‘m')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('radio', { name: 'blok' }))
    expect(screen.getByText('Ulgurji narx: 15 500 so‘m')).toBeInTheDocument()
    expect(amount()).toHaveValue('')
    expect(amount()).toHaveAccessibleDescription('Ulgurji narx: 15 500 so‘m')

    type(amount(), '15 000')
    save()

    expect(await screen.findByRole('status')).toHaveTextContent('Narx saqlandi: Batonchik.')
    expect(changes(calls)).toEqual([
      {
        method: 'PUT',
        path: priceOf(bar, 'BLOCK'),
        body: { priceUzs: '15000', version: null },
        csrf: CSRF,
      },
    ])
    // The form is gone and the list was read again.
    expect(screen.queryByRole('heading', { name: 'Yangi narx' })).toBeNull()
    expect(await screen.findByRole('listitem', { name: 'Batonchik' })).toBeInTheDocument()
    expect(screen.getByText('Kelishilgan narxlar: 1')).toBeInTheDocument()
  })

  it('offers a type-B product by the box only, and says what is wrong with the price before sending it', async () => {
    const calls = api({
      [LIST]: [200, { items: [] }],
      [PRODUCTS]: [200, pageOf([wafers])],
      [`PUT ${priceOf(wafers, 'BOX')}`]: [200, { item: forBox }],
    })
    open()

    await choose('WF', 'Vafli WF-001')
    expect(
      screen.getAllByRole('radio').map((option) => (option as HTMLInputElement).value),
    ).toEqual(['BOX', 'PIECE'])

    save()
    expect(screen.getByText('Narxni butun so‘mda, raqam bilan yozing.')).toBeInTheDocument()
    expect(amount()).toBeInvalid()
    expect(amount()).toHaveAccessibleDescription(
      'Ulgurji narx: 15 000 so‘m Narxni butun so‘mda, raqam bilan yozing.',
    )
    type(amount(), '29')
    save()
    // 60 pieces in the box: under 30 so'm a piece would cost nothing.
    expect(
      screen.getByText('Narx kamida 30 so‘m bo‘lsin: undan pastida bir dona narxi nolga tushadi.'),
    ).toBeInTheDocument()
    expect(changes(calls)).toEqual([])

    type(amount(), '30')
    save()
    expect(await screen.findByRole('status')).toHaveTextContent('Narx saqlandi: Vafli.')
    expect(changes(calls).map((call) => call.body)).toEqual([{ priceUzs: '30', version: null }])
  })

  it('says so when the package has no listed price of its own to compare with', async () => {
    api({ [LIST]: [200, { items: [] }], [PRODUCTS]: [200, pageOf([wafers])] })
    open()

    await choose('WF', 'Vafli WF-001')
    fireEvent.click(screen.getByRole('radio', { name: 'dona' }))
    expect(screen.getByText('Bu qadoqning alohida ulgurji narxi yo‘q')).toBeInTheDocument()
  })

  it('changes the price a package already has instead of agreeing a second one', async () => {
    const calls = api({
      // The wafers have a price for the box; the bar has one for the block only.
      [LIST]: [200, { items: [forBlock, forBox] }],
      [PRODUCTS]: [200, pageOf([bar])],
      ...both,
      [`PUT ${priceOf(bar, 'BLOCK')}`]: [
        200,
        { item: { ...forBlock, priceUzs: '14800', version: 4 } },
      ],
    })
    open()
    await screen.findByRole('listitem', { name: 'Batonchik' })

    await choose('CH-001', 'Batonchik CH-001')
    // The box has no agreed price: nothing is replaced.
    expect(screen.queryByText(/o‘rniga yangi narx qo‘yiladi/)).toBeNull()
    expect(amount()).toHaveValue('')
    fireEvent.click(screen.getByRole('radio', { name: 'blok' }))
    expect(
      screen.getByText(
        'Bu qadoq uchun 15 000 so‘m kelishilgan. Saqlasangiz, o‘rniga yangi narx qo‘yiladi.',
      ),
    ).toBeInTheDocument()
    expect(amount()).toHaveValue('15 000')
    // Back at the box, the field starts empty again.
    fireEvent.click(screen.getByRole('radio', { name: 'quti' }))
    expect(amount()).toHaveValue('')
    fireEvent.click(screen.getByRole('radio', { name: 'blok' }))

    type(amount(), '14800')
    save()
    await screen.findByRole('status')
    expect(changes(calls).map((call) => call.body)).toEqual([{ priceUzs: '14800', version: 3 }])
  })

  it('says when nothing was found, when more was found than shown, and lets another product be chosen', async () => {
    const calls = api({
      [LIST]: [200, { items: [] }],
      [PRODUCTS]: [
        [200, pageOf([])],
        [200, pageOf([wafers, bar], 31)],
      ],
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Narx qo‘shish' }))
    // Nothing is asked for until something is typed.
    fireEvent.click(screen.getByRole('button', { name: 'Qidirish' }))
    expect(calls.filter((call) => call.path.startsWith('/api/admin/products'))).toEqual([])

    const search = screen.getByRole('searchbox', { name: 'Mahsulot nomi yoki SKU' })
    type(search, '   ')
    fireEvent.click(screen.getByRole('button', { name: 'Qidirish' }))
    expect(calls.filter((call) => call.path.startsWith('/api/admin/products'))).toEqual([])
    type(search, 'yo‘q narsa')
    fireEvent.click(screen.getByRole('button', { name: 'Qidirish' }))
    expect(await screen.findByText('Bunday mahsulot topilmadi.')).toBeInTheDocument()

    type(search, 'a')
    fireEvent.click(screen.getByRole('button', { name: 'Qidirish' }))
    expect(
      await screen.findByText('Yana 29 ta mahsulot topildi. Nomini aniqroq yozing.'),
    ).toBeInTheDocument()
    expect(screen.queryByText('Bunday mahsulot topilmadi.')).toBeNull()

    fireEvent.click(screen.getByRole('button', { name: 'Vafli WF-001' }))
    expect(screen.queryByRole('searchbox')).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Boshqa mahsulot' }))
    // The search is as it was left, with what it found.
    expect(screen.getByRole('searchbox')).toHaveValue('a')
    fireEvent.click(await screen.findByRole('button', { name: 'Batonchik CH-001' }))
    expect(screen.getByRole('radio', { name: 'blok' })).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Bekor qilish' }))
    expect(screen.queryByRole('heading', { name: 'Yangi narx' })).toBeNull()
    expect(screen.getByRole('button', { name: 'Narx qo‘shish' })).toBeInTheDocument()
    expect(changes(calls)).toEqual([])
  })

  it('offers to search again when the products could not be read', async () => {
    api({
      [LIST]: [200, { items: [] }],
      [PRODUCTS]: [failure(500, 'INTERNAL_ERROR'), [200, pageOf([wafers])]],
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Narx qo‘shish' }))
    type(screen.getByRole('searchbox'), 'vafli')
    fireEvent.click(screen.getByRole('button', { name: 'Qidirish' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Qayta urinish' }))
    expect(await screen.findByRole('button', { name: 'Vafli WF-001' })).toBeInTheDocument()
  })

  it.each([
    ['UNSUPPORTED_UNIT', 'Bu mahsulotning bu qadoqda alohida narxi yo‘q.'],
    ['INVALID_MONEY', 'Narx juda past: bir dona narxi nolga tushadi.'],
  ])('keeps the form and says why when the API refuses with %s', async (code, said) => {
    api({
      [LIST]: [200, { items: [] }],
      [PRODUCTS]: [200, pageOf([wafers])],
      [`PUT ${priceOf(wafers, 'BOX')}`]: failure(400, code),
    })
    open()

    await choose('WF', 'Vafli WF-001')
    type(amount(), '14000')
    save()

    expect(await screen.findByRole('alert')).toHaveTextContent(said)
    expect(amount()).toHaveValue('14000')
    expect(screen.queryByRole('status')).toBeNull()
    // Leaving the form leaves the refusal behind.
    fireEvent.click(screen.getByRole('button', { name: 'Bekor qilish' }))
    fireEvent.click(screen.getByRole('button', { name: 'Narx qo‘shish' }))
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('drops the form and reads the list again when the price was agreed meanwhile', async () => {
    const calls = api({
      [LIST]: [
        [200, { items: [] }],
        [200, { items: [forBox] }],
      ],
      [PRODUCTS]: [200, pageOf([wafers])],
      [product(wafers)]: [200, { item: wafers }],
      [`PUT ${priceOf(wafers, 'BOX')}`]: failure(409, 'VERSION_CONFLICT'),
    })
    open()

    await choose('WF', 'Vafli WF-001')
    type(amount(), '13000')
    save()

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Bu narx orada o‘zgargan. Ro‘yxat yangilandi; qarab, qaytadan urinib ko‘ring.',
    )
    expect(screen.queryByRole('heading', { name: 'Yangi narx' })).toBeNull()
    expect(await screen.findByRole('listitem', { name: 'Vafli' })).toBeInTheDocument()
    expect(calls.filter((call) => call.path === PRICES)).toHaveLength(2)
    // Beginning anything else takes the notice away.
    await unfold('Vafli')
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('sends the price again when the catalog was busy', async () => {
    const calls = api({
      [LIST]: [200, { items: [] }],
      [PRODUCTS]: [200, pageOf([wafers])],
      [`PUT ${priceOf(wafers, 'BOX')}`]: [failure(409, 'CATALOG_BUSY'), [200, { item: forBox }]],
    })
    open()

    await choose('WF', 'Vafli WF-001')
    type(amount(), '14000')
    save()

    expect(await screen.findByRole('status')).toHaveTextContent('Narx saqlandi: Vafli.')
    expect(changes(calls)).toHaveLength(2)
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('cannot be sent twice while it is on its way', async () => {
    api({ [LIST]: [200, { items: [] }], [PRODUCTS]: [200, pageOf([wafers])] })
    const answered = fetch
    let finish: (response: Response) => void = () => undefined
    const sent = vi.fn<typeof fetch>((input, init) =>
      init?.method === 'PUT'
        ? new Promise<Response>((resolve) => (finish = resolve))
        : answered(input, init),
    )
    vi.stubGlobal('fetch', sent)
    open()

    await choose('WF', 'Vafli WF-001')
    type(amount(), '14000')
    save()

    const sending = await screen.findByRole('button', { name: 'Kutib turing…' })
    expect(sending).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Bekor qilish' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Boshqa mahsulot' })).toBeDisabled()
    await waitFor(() =>
      expect(sent.mock.calls.some(([, init]) => init?.method === 'PUT')).toBe(true),
    )
    finish(new Response(JSON.stringify({ item: forBox }), { status: 200 }))
    expect(await screen.findByRole('status')).toBeInTheDocument()
    expect(sent.mock.calls.filter(([, init]) => init?.method === 'PUT')).toHaveLength(1)
  })
})

describe('PersonalPricesPage: an agreed price', () => {
  it('is changed on the version it was read with', async () => {
    const changed = { ...forBlock, priceUzs: '14500', version: 4 }
    const calls = api({
      [LIST]: [
        [200, { items: [forBlock] }],
        [200, { items: [changed] }],
      ],
      ...both,
      [`PUT ${priceOf(bar, 'BLOCK')}`]: [200, { item: changed }],
    })
    open()

    await unfold('Batonchik')
    fireEvent.click(screen.getByRole('button', { name: 'Narxni o‘zgartirish' }))
    const form = screen.getByRole('form', { name: 'Narxni o‘zgartirish' })
    const field = within(form).getByLabelText('Kelishilgan narx, so‘m')
    // The form starts from what is agreed, and does not warn about replacing it.
    expect(field).toHaveValue('15 000')
    expect(within(form).queryByText(/o‘rniga yangi narx qo‘yiladi/)).toBeNull()
    type(field, '5')
    save()
    expect(
      within(form).getByText(
        'Narx kamida 30 so‘m bo‘lsin: undan pastida bir dona narxi nolga tushadi.',
      ),
    ).toBeInTheDocument()
    expect(changes(calls)).toEqual([])

    type(field, '14 500')
    save()

    expect(await screen.findByRole('status')).toHaveTextContent('Narx saqlandi: Batonchik.')
    expect(changes(calls)).toEqual([
      {
        method: 'PUT',
        path: priceOf(bar, 'BLOCK'),
        body: { priceUzs: '14500', version: 3 },
        csrf: CSRF,
      },
    ])
    // The row stays open, back at what it offers, with the new price.
    expect(screen.queryByRole('form')).toBeNull()
    expect(
      within(row('Batonchik')).getByRole('button', { name: 'Narxni o‘zgartirish' }),
    ).toBeVisible()
    await waitFor(() =>
      expect(summary('Batonchik')).toHaveAccessibleDescription(
        'blok 14 500 so‘m Ulgurji narx: 15 500 so‘m',
      ),
    )
  })

  it('goes back to what the row offers when the change is given up', async () => {
    const calls = api({ [LIST]: [200, { items: [forBlock] }], ...both })
    open()

    await unfold('Batonchik')
    fireEvent.click(screen.getByRole('button', { name: 'Narxni o‘zgartirish' }))
    type(amount(), '1')
    fireEvent.click(screen.getByRole('button', { name: 'Bekor qilish' }))
    expect(screen.queryByRole('form')).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Narxni o‘zgartirish' }))
    // What was typed and given up is not kept.
    expect(amount()).toHaveValue('15 000')
    expect(changes(calls)).toEqual([])
  })

  it('is withdrawn only after a yes', async () => {
    const calls = api({
      [LIST]: [
        [200, { items: [forBlock, forBox] }],
        [200, { items: [forBox] }],
      ],
      ...both,
      [`DELETE ${priceOf(bar, 'BLOCK')}`]: [200, { ok: true }],
    })
    open()

    await unfold('Batonchik')
    const offered = within(row('Batonchik')).getByRole('button', { name: 'Olib tashlash' })
    expect(offered).toHaveAttribute('data-danger', 'true')
    fireEvent.click(offered)
    const question = screen.getByRole('group', {
      name: '“Batonchik” (blok) uchun kelishilgan narx olib tashlansinmi? Mijoz ro‘yxatdagi narxni to‘laydi.',
    })
    fireEvent.click(within(question).getByRole('button', { name: 'Bekor qilish' }))
    expect(screen.queryByRole('group')).toBeNull()
    expect(changes(calls)).toEqual([])

    fireEvent.click(within(row('Batonchik')).getByRole('button', { name: 'Olib tashlash' }))
    fireEvent.click(
      within(screen.getByRole('group')).getByRole('button', { name: 'Olib tashlash' }),
    )

    expect(await screen.findByRole('status')).toHaveTextContent('Narx olib tashlandi: Batonchik.')
    expect(changes(calls)).toEqual([
      { method: 'DELETE', path: priceOf(bar, 'BLOCK'), body: { version: 3 }, csrf: CSRF },
    ])
    await waitFor(() => expect(screen.queryByRole('listitem', { name: 'Batonchik' })).toBeNull())
    expect(screen.getByText('Kelishilgan narxlar: 1')).toBeInTheDocument()
  })

  it.each([
    [
      'changed',
      409,
      'VERSION_CONFLICT',
      'Bu narx orada o‘zgargan. Ro‘yxat yangilandi; qarab, qaytadan urinib ko‘ring.',
    ],
    ['withdrawn', 404, 'NOT_FOUND', 'Mijoz, mahsulot yoki narx topilmadi. Ro‘yxat yangilandi.'],
  ])(
    'folds the row and reads the list again when the price was %s meanwhile',
    async (_, status, code, said) => {
      const calls = api({
        [LIST]: [200, { items: [forBlock] }],
        ...both,
        [`PUT ${priceOf(bar, 'BLOCK')}`]: failure(status, code),
        [`DELETE ${priceOf(bar, 'BLOCK')}`]: failure(status, code),
      })
      open()

      await unfold('Batonchik')
      fireEvent.click(screen.getByRole('button', { name: 'Narxni o‘zgartirish' }))
      type(amount(), '14000')
      save()
      expect(await screen.findByRole('alert')).toHaveTextContent(said)
      expect(summary('Batonchik')).toHaveAttribute('aria-expanded', 'false')
      await waitFor(() => expect(calls.filter((call) => call.path === PRICES)).toHaveLength(2))

      await unfold('Batonchik')
      expect(screen.queryByRole('alert')).toBeNull()
      fireEvent.click(screen.getByRole('button', { name: 'Olib tashlash' }))
      fireEvent.click(
        within(screen.getByRole('group')).getByRole('button', { name: 'Olib tashlash' }),
      )
      expect(await screen.findByRole('alert')).toHaveTextContent(said)
      expect(summary('Batonchik')).toHaveAttribute('aria-expanded', 'false')
      await waitFor(() => expect(calls.filter((call) => call.path === PRICES)).toHaveLength(3))
    },
  )

  it('says in the row why a change or a withdrawal was refused, and forgets it with the next step', async () => {
    api({
      [LIST]: [200, { items: [forBlock] }],
      ...both,
      [`PUT ${priceOf(bar, 'BLOCK')}`]: failure(400, 'INVALID_MONEY'),
      [`DELETE ${priceOf(bar, 'BLOCK')}`]: failure(403, 'FORBIDDEN'),
    })
    open()

    await unfold('Batonchik')
    fireEvent.click(screen.getByRole('button', { name: 'Narxni o‘zgartirish' }))
    type(amount(), '14000')
    save()
    expect(await within(row('Batonchik')).findByRole('alert')).toHaveTextContent(
      'Narx juda past: bir dona narxi nolga tushadi.',
    )
    expect(amount()).toHaveValue('14000')

    fireEvent.click(screen.getByRole('button', { name: 'Bekor qilish' }))
    expect(screen.queryByRole('alert')).toBeNull()
    // Begun again, the change starts clean; so does a new price.
    fireEvent.click(screen.getByRole('button', { name: 'Narxni o‘zgartirish' }))
    expect(screen.queryByRole('alert')).toBeNull()
    save()
    expect(await within(row('Batonchik')).findByRole('alert')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Narx qo‘shish' }))
    expect(screen.queryByRole('alert')).toBeNull()
    await unfold('Batonchik')
    fireEvent.click(screen.getByRole('button', { name: 'Olib tashlash' }))
    // The refused change says nothing about the withdrawal that was not tried yet.
    expect(screen.queryByRole('alert')).toBeNull()
    fireEvent.click(
      within(screen.getByRole('group')).getByRole('button', { name: 'Olib tashlash' }),
    )
    expect(await within(row('Batonchik')).findByRole('alert')).not.toHaveTextContent(
      'Narx juda past',
    )
    expect(screen.getByRole('group')).toBeInTheDocument()
  })

  it('cannot be withdrawn twice while the first is on its way', async () => {
    api({ [LIST]: [200, { items: [forBlock] }], ...both })
    const answered = fetch
    let finish: (response: Response) => void = () => undefined
    const sent = vi.fn<typeof fetch>((input, init) =>
      init?.method === 'DELETE'
        ? new Promise<Response>((resolve) => (finish = resolve))
        : answered(input, init),
    )
    vi.stubGlobal('fetch', sent)
    open()

    await unfold('Batonchik')
    fireEvent.click(screen.getByRole('button', { name: 'Olib tashlash' }))
    const question = screen.getByRole('group')
    fireEvent.click(within(question).getByRole('button', { name: 'Olib tashlash' }))

    expect(await within(question).findByRole('button', { name: 'Kutib turing…' })).toBeDisabled()
    expect(within(question).getByRole('button', { name: 'Bekor qilish' })).toBeDisabled()
    await waitFor(() =>
      expect(sent.mock.calls.some(([, init]) => init?.method === 'DELETE')).toBe(true),
    )
    finish(new Response(JSON.stringify({ ok: true }), { status: 200 }))
    expect(await screen.findByRole('status')).toBeInTheDocument()
    expect(sent.mock.calls.filter(([, init]) => init?.method === 'DELETE')).toHaveLength(1)
  })
})
