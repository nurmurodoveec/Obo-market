import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Outlet, useLocation } from 'react-router-dom'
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
import { bar, chocolate, seasonal, unpriced, wafers } from '../testing'
import { ProductEditPage } from './ProductEditPage'

const CATEGORIES = 'GET /api/admin/categories'
const one = (id: string) => `/api/admin/products/${id}`
const both = [200, { items: [chocolate, seasonal] }] as const

function List() {
  const location = useLocation()
  return (
    <p>
      list {location.search} {JSON.stringify(location.state)}
    </p>
  )
}

function open(path: string, signedIn = administrator, from?: string) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  const router = show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { index: true, element: <p>workspace home</p> },
          { path: 'products', element: <List /> },
          { path: 'products/new', element: <ProductEditPage /> },
          { path: 'products/:id', element: <ProductEditPage /> },
          { path: 'categories', element: <p>categories</p> },
        ],
      },
    ],
    // The state rides along the way a link's does: there from the first render, not sent after it.
    from === undefined ? path : ({ pathname: path, state: { from } } as unknown as string),
  )
  return router
}
const type = (label: string, value: string, within_: HTMLElement = document.body) =>
  fireEvent.change(within(within_).getByLabelText(label), { target: { value } })
const tier = (name: string) => screen.getByRole('group', { name })
const changes = (calls: Call[]) => calls.filter((call) => call.method !== 'GET')

afterEach(() => vi.unstubAllGlobals())

describe('ProductEditPage — a new product', () => {
  it('sends a type-B product and goes back to the list it came from', async () => {
    const calls = api({
      [CATEGORIES]: both,
      'POST /api/admin/products': [201, { item: { ...wafers, nameUz: 'Yangi vafli' } }],
    })
    open('/admin/products/new', administrator, '?active=true')

    expect(await screen.findByRole('heading', { level: 1, name: 'Yangi mahsulot' })).toBeVisible()
    const form = await screen.findByRole('form', { name: 'Yangi mahsulot' })
    expect(within(form).getByLabelText('SKU (artikul)')).not.toHaveAttribute('readonly')
    expect(within(form).getByLabelText('Sotuvda')).toBeChecked()
    expect(within(form).getByRole('radio', { name: 'Quti → dona' })).toBeChecked()
    expect(within(form).queryByLabelText('Bir qutida nechta blok')).toBeNull()

    type('SKU (artikul)', ' WF-002 ')
    type('Shtrix-kod', '4780000000028')
    fireEvent.change(screen.getByLabelText('Kategoriya'), { target: { value: chocolate.id } })
    type('Nomi — o‘zbekcha (lotin)', 'Yangi vafli')
    type('Nomi — ruscha', 'Новые вафли')
    type('Tavsif — o‘zbekcha', 'Qarsildoq')
    type('Bir qutida nechta dona', '60')
    type('Quti narxi, so‘m', '16 000', tier('Chakana'))
    type('Dona narxi, so‘m (ixtiyoriy)', '300', tier('Chakana'))
    type('Quti narxi, so‘m', '15000', tier('Ulgurji'))
    fireEvent.click(within(form).getByRole('button', { name: 'Saqlash' }))

    expect(await screen.findByText(/^list \?active=true/)).toHaveTextContent(
      '{"outcome":{"kind":"saved","name":"Yangi vafli"}}',
    )
    expect(changes(calls)).toEqual([
      {
        method: 'POST',
        path: '/api/admin/products',
        csrf: CSRF,
        body: {
          sku: 'WF-002',
          barcode: '4780000000028',
          categoryId: chocolate.id,
          nameRu: 'Новые вафли',
          nameUz: 'Yangi vafli',
          nameUzc: null,
          nameEn: null,
          descriptionRu: null,
          descriptionUz: 'Qarsildoq',
          packType: 'B',
          piecesPerBox: 60,
          blocksPerBox: null,
          piecesPerBlock: null,
          active: true,
          prices: { retail: { BOX: '16000', PIECE: '300' }, wholesale: { BOX: '15000' } },
          allowedUnits: ['BOX', 'PIECE'],
        },
      },
    ])
  })

  it('names what has to be put right, goes to the first such field and asks the API nothing', async () => {
    const calls = api({ [CATEGORIES]: both })
    open('/admin/products/new')

    fireEvent.click(await screen.findByRole('button', { name: 'Saqlash' }))

    expect(screen.getByRole('alert')).toHaveTextContent('Belgilangan maydonlarni to‘g‘rilang.')
    const sku = screen.getByLabelText('SKU (artikul)')
    expect(sku).toHaveFocus()
    expect(sku).toHaveAccessibleDescription(/Bu maydonni to‘ldiring\./)
    expect(sku).toBeInvalid()
    expect(screen.getByLabelText('Kategoriya')).toHaveAccessibleDescription('Kategoriyani tanlang.')
    expect(screen.getByLabelText('Nomi — o‘zbekcha (lotin)')).toHaveAccessibleDescription(
      'O‘zbekcha (lotin) nomni kiriting.',
    )
    expect(screen.getByLabelText('Bir qutida nechta dona')).toHaveAccessibleDescription(
      '1 dan boshlab butun son kiriting.',
    )
    expect(screen.getAllByText('Narxni so‘mda, butun son bilan kiriting.')).toHaveLength(2)
    expect(changes(calls)).toEqual([])

    // a field stops being marked as soon as it is touched
    type('SKU (artikul)', 'WF-002')
    expect(screen.getByLabelText('SKU (artikul)')).toBeValid()
    expect(screen.queryByText('Bu maydonni to‘ldiring.')).toBeNull()
  })

  it('says the least a box may cost before a piece would cost nothing', async () => {
    api({ [CATEGORIES]: both })
    open('/admin/products/new')
    await screen.findByRole('form')

    type('Bir qutida nechta dona', '60')
    type('Quti narxi, so‘m', '29', tier('Chakana'))
    type('Quti narxi, so‘m', '30', tier('Ulgurji'))
    fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))

    expect(within(tier('Chakana')).getByLabelText('Quti narxi, so‘m')).toHaveAccessibleDescription(
      'Kamida 30 so‘m bo‘lsin: aks holda bir dona narxi nolga teng bo‘lib qoladi.',
    )
    expect(within(tier('Ulgurji')).getByLabelText('Quti narxi, so‘m')).toBeValid()
  })

  it('shows what a piece comes to and puts the thousands apart', async () => {
    api({ [CATEGORIES]: both })
    open('/admin/products/new')
    await screen.findByRole('form')

    type('Bir qutida nechta dona', '60')
    const box = within(tier('Chakana')).getByLabelText('Quti narxi, so‘m')
    fireEvent.change(box, { target: { value: '16000' } })
    fireEvent.blur(box)

    expect(box).toHaveValue('16 000')
    // 16 000 / 60 = 266.67, rounded half up
    expect(within(tier('Chakana')).getByText('Bir dona 267 so‘mga tushadi.')).toBeInTheDocument()
    // a piece with a price of its own needs no working out
    type('Dona narxi, so‘m (ixtiyoriy)', '300', tier('Chakana'))
    expect(within(tier('Chakana')).queryByText(/so‘mga tushadi/)).toBeNull()
    // what is not an amount is left as typed
    fireEvent.change(box, { target: { value: '16 ming' } })
    fireEvent.blur(box)
    expect(box).toHaveValue('16 ming')
  })

  it('switches to blocks for type A, works the box out and starts the smaller prices over', async () => {
    const calls = api({
      [CATEGORIES]: [200, { items: [chocolate] }],
      'POST /api/admin/products': [201, { item: bar }],
    })
    open('/admin/products/new')
    await screen.findByRole('form')
    // the only category there is needs no choosing
    expect(screen.getByLabelText('Kategoriya')).toHaveValue(chocolate.id)

    type('Dona narxi, so‘m (ixtiyoriy)', '300', tier('Chakana'))
    fireEvent.click(screen.getByLabelText('Dona'))
    fireEvent.click(screen.getByRole('radio', { name: 'Quti → blok → dona' }))

    expect(screen.queryByLabelText('Bir qutida nechta dona')).toBeNull()
    expect(within(tier('Chakana')).getByLabelText('Blok narxi, so‘m')).toHaveValue('')
    expect(screen.getByLabelText('Quti')).toBeChecked()
    expect(screen.getByLabelText('Blok')).toBeChecked()
    expect(screen.queryByLabelText('Dona')).toBeNull()

    type('SKU (artikul)', 'CH-001')
    type('Nomi — o‘zbekcha (lotin)', 'Batonchik')
    type('Bir qutida nechta blok', '12')
    expect(screen.queryByText(/Bir qutida jami/)).toBeNull()
    type('Bir blokda nechta dona', '60')
    expect(screen.getByText('Bir qutida jami 720 dona.')).toBeInTheDocument()
    type('Quti narxi, so‘m', '190000', tier('Chakana'))
    type('Blok narxi, so‘m', '16000', tier('Chakana'))
    expect(within(tier('Chakana')).getByText('Bir dona 267 so‘mga tushadi.')).toBeInTheDocument()
    type('Quti narxi, so‘m', '180000', tier('Ulgurji'))
    type('Blok narxi, so‘m', '15500', tier('Ulgurji'))
    fireEvent.click(screen.getByLabelText('Quti'))
    fireEvent.click(screen.getByLabelText('Sotuvda'))
    fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))

    await screen.findByText(/^list/)
    expect(changes(calls)[0]?.body).toMatchObject({
      packType: 'A',
      piecesPerBox: 720,
      blocksPerBox: 12,
      piecesPerBlock: 60,
      active: false,
      prices: {
        retail: { BOX: '190000', BLOCK: '16000' },
        wholesale: { BOX: '180000', BLOCK: '15500' },
      },
      allowedUnits: ['BLOCK'],
    })
  })

  it('wants at least one package on sale', async () => {
    api({ [CATEGORIES]: [200, { items: [chocolate] }] })
    open('/admin/products/new')
    await screen.findByRole('form')

    fireEvent.click(screen.getByLabelText('Quti'))
    fireEvent.click(screen.getByLabelText('Dona'))
    fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))

    expect(screen.getByText('Kamida bitta qadoqni tanlang.')).toBeInTheDocument()
    fireEvent.click(screen.getByLabelText('Dona'))
    expect(screen.queryByText('Kamida bitta qadoqni tanlang.')).toBeNull()
  })

  it('keeps what was typed and says why when the API refuses', async () => {
    api({
      [CATEGORIES]: [200, { items: [chocolate] }],
      'POST /api/admin/products': failure(409, 'CATALOG_CONFLICT'),
    })
    open('/admin/products/new')
    await screen.findByRole('form')

    type('SKU (artikul)', 'WF-001')
    type('Nomi — o‘zbekcha (lotin)', 'Vafli')
    type('Bir qutida nechta dona', '60')
    type('Quti narxi, so‘m', '16000', tier('Chakana'))
    type('Quti narxi, so‘m', '15000', tier('Ulgurji'))
    fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Bunday SKU bilan mahsulot allaqachon bor.',
    )
    expect(screen.getByLabelText('SKU (artikul)')).toHaveValue('WF-001')
    expect(screen.getByLabelText('Nomi — o‘zbekcha (lotin)')).toHaveValue('Vafli')
  })

  it('sends the administrator to create a category first when there is none', async () => {
    api({ [CATEGORIES]: [200, { items: [] }] })
    open('/admin/products/new')

    expect(
      await screen.findByText('Mahsulot qo‘shishdan oldin kamida bitta kategoriya yarating.'),
    ).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Kategoriyalar' })).toHaveAttribute(
      'href',
      '/admin/categories',
    )
    expect(screen.queryByRole('form')).toBeNull()
  })

  it('offers no deletion for something that does not exist yet', async () => {
    api({ [CATEGORIES]: both })
    open('/admin/products/new')
    await screen.findByRole('form')

    expect(screen.queryByRole('button', { name: 'Butunlay o‘chirish' })).toBeNull()
  })
})

describe('ProductEditPage — a stored product', () => {
  it('opens on what is stored and sends the change with its version', async () => {
    const calls = api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [200, { item: wafers }],
      [`PATCH ${one(wafers.id)}`]: [200, { item: { ...wafers, version: 5 } }],
    })
    open(one(wafers.id).replace('/api', ''), administrator, '?q=vaf&page=2')

    const form = await screen.findByRole('form', { name: 'Mahsulotni tahrirlash' })
    const sku = within(form).getByLabelText('SKU (artikul)')
    expect(sku).toHaveValue('WF-001')
    expect(sku).toHaveAttribute('readonly')
    expect(sku).toHaveAccessibleDescription('SKU o‘zgartirilmaydi.')
    expect(within(form).getByLabelText('Kategoriya')).toHaveValue(chocolate.id)
    expect(within(form).getByLabelText('Nomi — o‘zbekcha (kirill)')).toHaveValue('Вафлилар')
    expect(within(form).getByLabelText('Bir qutida nechta dona')).toHaveValue('60')
    expect(within(tier('Chakana')).getByLabelText('Quti narxi, so‘m')).toHaveValue('16 000')
    expect(within(tier('Chakana')).getByLabelText('Dona narxi, so‘m (ixtiyoriy)')).toHaveValue(
      '300',
    )
    expect(within(tier('Ulgurji')).getByLabelText('Dona narxi, so‘m (ixtiyoriy)')).toHaveValue('')
    expect(screen.getByRole('link', { name: 'Mahsulotlar' })).toHaveAttribute(
      'href',
      '/admin/products?q=vaf&page=2',
    )
    expect(screen.getByRole('link', { name: 'Bekor qilish' })).toHaveAttribute(
      'href',
      '/admin/products?q=vaf&page=2',
    )
    // on sale: nothing to delete yet
    expect(screen.queryByRole('button', { name: 'Butunlay o‘chirish' })).toBeNull()

    type('Quti narxi, so‘m', '17 500', tier('Chakana'))
    fireEvent.click(within(form).getByRole('button', { name: 'Saqlash' }))

    expect(await screen.findByText(/^list \?q=vaf&page=2/)).toHaveTextContent(
      '{"outcome":{"kind":"saved","name":"Vafli"}}',
    )
    expect(changes(calls)).toEqual([
      {
        method: 'PATCH',
        path: one(wafers.id),
        csrf: CSRF,
        body: {
          version: 4,
          sku: 'WF-001',
          barcode: '4780000000011',
          categoryId: chocolate.id,
          nameRu: 'Вафли',
          nameUz: 'Vafli',
          nameUzc: 'Вафлилар',
          nameEn: null,
          descriptionRu: null,
          descriptionUz: 'Qarsildoq vafli',
          packType: 'B',
          piecesPerBox: 60,
          blocksPerBox: null,
          piecesPerBlock: null,
          active: true,
          prices: { retail: { BOX: '17500', PIECE: '300' }, wholesale: { BOX: '15000' } },
          allowedUnits: ['PIECE', 'BOX'],
        },
      },
    ])
  })

  it('starts over on the new version when the product was changed meanwhile', async () => {
    api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [
        [200, { item: wafers }],
        [200, { item: { ...wafers, version: 5, nameUz: 'Vafli (yangi)' } }],
      ],
      [`PATCH ${one(wafers.id)}`]: failure(409, 'VERSION_CONFLICT'),
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    type('Nomi — o‘zbekcha (lotin)', 'Mening nomim')
    fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('boshqa joyda o‘zgartirilgan')
    await waitFor(() =>
      expect(screen.getByLabelText('Nomi — o‘zbekcha (lotin)')).toHaveValue('Vafli (yangi)'),
    )
    expect(screen.getByRole('alert')).toHaveTextContent('boshqa joyda o‘zgartirilgan')
  })

  it('keeps what is being typed when a fresher copy arrives after an ordinary refusal', async () => {
    const calls = api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [
        [200, { item: wafers }],
        [200, { item: { ...wafers, version: 5, nameUz: 'Boshqa nom' } }],
      ],
      [`PATCH ${one(wafers.id)}`]: failure(409, 'OVERRIDE_INCOMPATIBLE'),
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    type('Bir qutida nechta dona', '90')
    fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('shaxsiy narxlari bor')
    await waitFor(() =>
      expect(
        calls.filter((call) => call.path === one(wafers.id) && call.method === 'GET'),
      ).toHaveLength(2),
    )
    expect(screen.getByLabelText('Bir qutida nechta dona')).toHaveValue('90')
    expect(screen.getByLabelText('Nomi — o‘zbekcha (lotin)')).toHaveValue('Vafli')
  })

  it('goes back to the list when the product was deleted meanwhile', async () => {
    api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [200, { item: wafers }],
      [`PATCH ${one(wafers.id)}`]: failure(404, 'NOT_FOUND'),
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))

    expect(await screen.findByText(/^list/)).toHaveTextContent(
      '{"outcome":{"kind":"gone","name":"Vafli"}}',
    )
  })

  it('does not insist on an Uzbek name the stored product never had', async () => {
    const calls = api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [200, { item: { ...wafers, nameUz: '' } }],
      [`PATCH ${one(wafers.id)}`]: failure(400, 'UZ_NAME_REQUIRED'),
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    type('Nomi — ruscha', 'Вафли новые')
    fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))

    // the browser lets it through; the API decides, and its answer is shown
    expect(await screen.findByRole('alert')).toHaveTextContent('O‘zbekcha (lotin) nom kerak')
    expect(changes(calls)).toHaveLength(1)
  })

  it('opens a product stored without prices with empty price fields and asks for them', async () => {
    const calls = api({
      [CATEGORIES]: both,
      [`GET ${one(unpriced.id)}`]: [200, { item: unpriced }],
    })
    open(`/admin/products/${unpriced.id}`)
    await screen.findByRole('form')

    expect(within(tier('Chakana')).getByLabelText('Quti narxi, so‘m')).toHaveValue('')
    expect(within(tier('Ulgurji')).getByLabelText('Quti narxi, so‘m')).toHaveValue('')
    fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))

    expect(screen.getAllByText('Narxni so‘mda, butun son bilan kiriting.')).toHaveLength(2)
    expect(changes(calls)).toEqual([])
  })

  it('says so when there is no such product', async () => {
    api({ [CATEGORIES]: both, [`GET ${one(wafers.id)}`]: failure(404, 'NOT_FOUND') })
    open(`/admin/products/${wafers.id}`)

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Bunday mahsulot yo‘q yoki o‘chirilgan.',
    )
    expect(screen.queryByRole('form')).toBeNull()
    expect(screen.getByRole('link', { name: 'Mahsulotlar' })).toHaveAttribute(
      'href',
      '/admin/products',
    )
  })

  it('treats an address that is not an id the same way', async () => {
    api({ [CATEGORIES]: both, 'GET /api/admin/products/WF-001': failure(400, 'INVALID_REQUEST') })
    open('/admin/products/WF-001')

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Bunday mahsulot yo‘q yoki o‘chirilgan.',
    )
  })

  it('offers to try again when the product cannot be read', async () => {
    api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [failure(500, 'INTERNAL_ERROR'), [200, { item: wafers }]],
    })
    open(`/admin/products/${wafers.id}`)

    fireEvent.click(await screen.findByRole('button', { name: 'Qayta urinish' }))
    expect(await screen.findByRole('form')).toBeInTheDocument()
  })

  it('ignores a "from" that is not a filter of the list', async () => {
    api({ [CATEGORIES]: both, [`GET ${one(wafers.id)}`]: [200, { item: wafers }] })
    open(`/admin/products/${wafers.id}`, administrator, '//elsewhere.test')
    await screen.findByRole('form')

    expect(screen.getByRole('link', { name: 'Bekor qilish' })).toHaveAttribute(
      'href',
      '/admin/products',
    )
  })
})

describe('ProductEditPage — deleting', () => {
  it('deletes an archived product only after asking', async () => {
    const calls = api({
      [CATEGORIES]: both,
      [`GET ${one(bar.id)}`]: [200, { item: bar }],
      [`DELETE ${one(bar.id)}`]: [200, { ok: true }],
    })
    open(`/admin/products/${bar.id}`, administrator, '?active=false')
    await screen.findByRole('form')

    // type A opens with its blocks and its block prices
    expect(screen.getByLabelText('Bir qutida nechta blok')).toHaveValue('12')
    expect(within(tier('Ulgurji')).getByLabelText('Blok narxi, so‘m')).toHaveValue('15 500')
    expect(screen.getByLabelText('Sotuvda')).not.toBeChecked()

    fireEvent.click(screen.getByRole('button', { name: 'Butunlay o‘chirish' }))
    expect(
      screen.getByText('“Batonchik” butunlay o‘chirilsinmi? Buni qaytarib bo‘lmaydi.'),
    ).toBeInTheDocument()
    expect(changes(calls)).toEqual([])
    fireEvent.click(
      within(screen.getByRole('group', { name: /butunlay o‘chirilsinmi/ })).getByRole('button', {
        name: 'Bekor qilish',
      }),
    )
    expect(screen.queryByText(/butunlay o‘chirilsinmi/)).toBeNull()
    expect(changes(calls)).toEqual([])

    fireEvent.click(screen.getByRole('button', { name: 'Butunlay o‘chirish' }))
    fireEvent.click(screen.getByRole('button', { name: 'Ha, o‘chirish' }))

    expect(await screen.findByText(/^list \?active=false/)).toHaveTextContent(
      '{"outcome":{"kind":"deleted","name":"Batonchik"}}',
    )
    expect(changes(calls)).toEqual([
      { method: 'DELETE', path: one(bar.id), csrf: CSRF, body: { version: 7 } },
    ])
  })

  it('says why a product that was ordered stays archived', async () => {
    api({
      [CATEGORIES]: both,
      [`GET ${one(bar.id)}`]: [200, { item: bar }],
      [`DELETE ${one(bar.id)}`]: failure(409, 'PRODUCT_IN_USE'),
    })
    open(`/admin/products/${bar.id}`)
    await screen.findByRole('form')

    fireEvent.click(screen.getByRole('button', { name: 'Butunlay o‘chirish' }))
    fireEvent.click(screen.getByRole('button', { name: 'Ha, o‘chirish' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'buyurtmalarda yoki shaxsiy narxlarda bor',
    )
    expect(screen.queryByText(/butunlay o‘chirilsinmi/)).toBeNull()
    expect(screen.getByRole('form')).toBeInTheDocument()
  })

  it('starts over when the product changed between the look and the deletion', async () => {
    api({
      [CATEGORIES]: both,
      [`GET ${one(bar.id)}`]: [
        [200, { item: bar }],
        [200, { item: { ...bar, version: 8, active: true } }],
      ],
      [`DELETE ${one(bar.id)}`]: failure(409, 'VERSION_CONFLICT'),
    })
    open(`/admin/products/${bar.id}`)
    await screen.findByRole('form')

    fireEvent.click(screen.getByRole('button', { name: 'Butunlay o‘chirish' }))
    fireEvent.click(screen.getByRole('button', { name: 'Ha, o‘chirish' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('boshqa joyda o‘zgartirilgan')
    // it is on sale again, so there is nothing to delete
    await waitFor(() => expect(screen.getByLabelText('Sotuvda')).toBeChecked())
    expect(screen.queryByRole('button', { name: 'Butunlay o‘chirish' })).toBeNull()
  })
})

describe('ProductEditPage — the picture', () => {
  const IMAGE = `POST ${one(wafers.id)}/image`
  const photo = '/api/media/0f8fad5b-d9cb-469f-a165-70867728950e.webp'
  const withPhoto = { ...wafers, version: 5, imageUrl: photo }
  const file = (name: string, content: BlobPart = 'picture bytes') =>
    new File([content], name, { type: 'image/jpeg' })
  const choose = (label: string, chosen: File) =>
    fireEvent.change(screen.getByLabelText(label), { target: { files: [chosen] } })

  it('says there is none yet, without a frame, and shows the one there is', async () => {
    api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [200, { item: wafers }],
      [`GET ${one(bar.id)}`]: [200, { item: bar }],
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    const section = screen.getByRole('region', { name: 'Rasm' })
    expect(within(section).getByText('Bu mahsulotda hali rasm yo‘q.')).toBeInTheDocument()
    expect(section.querySelector('img')).toBeNull()
    expect(within(section).getByLabelText('Rasm tanlash')).toHaveAttribute(
      'accept',
      'image/jpeg,image/png,image/webp',
    )
  })

  it('shows the picture a product has and offers to replace it', async () => {
    api({ [CATEGORIES]: both, [`GET ${one(bar.id)}`]: [200, { item: bar }] })
    open(`/admin/products/${bar.id}`)
    await screen.findByRole('form')

    expect(screen.getByRole('img', { name: 'Batonchik — joriy rasm' })).toHaveAttribute(
      'src',
      bar.imageUrl,
    )
    expect(screen.getByLabelText('Rasmni almashtirish')).toBeInTheDocument()
  })

  it('uploads the chosen file on the version shown and shows the new picture', async () => {
    const calls = api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [200, { item: wafers }],
      [IMAGE]: [200, { product: withPhoto }],
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    choose('Rasm tanlash', file('IMG_2041.JPEG'))

    expect(await screen.findByRole('status')).toHaveTextContent('Rasm yangilandi.')
    expect(screen.getByRole('img', { name: 'Vafli — joriy rasm' })).toHaveAttribute('src', photo)
    expect(screen.getByLabelText('Rasmni almashtirish')).toBeEnabled()
    expect(changes(calls)).toEqual([
      {
        method: 'POST',
        path: `${one(wafers.id)}/image`,
        csrf: CSRF,
        // the file's own name stays on the device; only what kind of file it is goes along
        body: { filename: 'photo.jpeg', contentBase64: btoa('picture bytes'), version: 4 },
      },
    ])
  })

  it('keeps what is typed in the form and saves it on the version the upload led to', async () => {
    const calls = api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [200, { item: wafers }],
      [IMAGE]: [200, { product: withPhoto }],
      [`PATCH ${one(wafers.id)}`]: [200, { item: { ...withPhoto, version: 6 } }],
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    type('Nomi — o‘zbekcha (lotin)', 'Yangi nom')
    choose('Rasm tanlash', file('a.png'))
    await screen.findByRole('status')

    expect(screen.getByLabelText('Nomi — o‘zbekcha (lotin)')).toHaveValue('Yangi nom')
    fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))
    await screen.findByText(/^list/)
    expect(changes(calls)[1]?.body).toMatchObject({ version: 5, nameUz: 'Yangi nom' })
  })

  it('uploads the next picture on the version the first one led to', async () => {
    const calls = api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [200, { item: wafers }],
      [IMAGE]: [
        [200, { product: withPhoto }],
        [200, { product: { ...withPhoto, version: 6 } }],
      ],
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    choose('Rasm tanlash', file('a.webp'))
    await screen.findByRole('status')
    choose('Rasmni almashtirish', file('b.jpg'))

    await waitFor(() => expect(changes(calls)).toHaveLength(2))
    expect(changes(calls).map((call) => call.body)).toMatchObject([
      { filename: 'photo.webp', version: 4 },
      { filename: 'photo.jpg', version: 5 },
    ])
  })

  it('does not send a file that is not a picture, is empty or is over five megabytes', async () => {
    const calls = api({ [CATEGORIES]: both, [`GET ${one(wafers.id)}`]: [200, { item: wafers }] })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    choose('Rasm tanlash', file('animation.gif'))
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Faqat JPEG, PNG yoki WebP fayl tanlang.',
    )
    choose('Rasm tanlash', file('photo.jpg.exe'))
    expect(screen.getByRole('alert')).toHaveTextContent('Faqat JPEG, PNG yoki WebP fayl tanlang.')

    choose('Rasm tanlash', file('empty.jpg', ''))
    expect(screen.getByRole('alert')).toHaveTextContent('Fayl 5 MB dan katta bo‘lmasin.')
    choose('Rasm tanlash', file('big.jpg', new Uint8Array(5 * 1024 * 1024 + 1)))
    expect(screen.getByRole('alert')).toHaveTextContent('Fayl 5 MB dan katta bo‘lmasin.')

    expect(changes(calls)).toEqual([])
  })

  it('sends a file of exactly five megabytes', async () => {
    const calls = api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [200, { item: wafers }],
      [IMAGE]: [200, { product: withPhoto }],
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    choose('Rasm tanlash', file('big.jpg', new Uint8Array(5 * 1024 * 1024)))

    expect(await screen.findByRole('status', {}, { timeout: 5000 })).toBeInTheDocument()
    expect(changes(calls)).toHaveLength(1)
  })

  it('says why the API refused a picture and leaves the old one', async () => {
    api({
      [CATEGORIES]: both,
      [`GET ${one(bar.id)}`]: [200, { item: bar }],
      [`POST ${one(bar.id)}/image`]: failure(400, 'INVALID_IMAGE'),
    })
    open(`/admin/products/${bar.id}`)
    await screen.findByRole('form')

    choose('Rasmni almashtirish', file('broken.jpg'))

    expect(await screen.findByRole('alert')).toHaveTextContent('yaroqli rasm emas yoki juda katta')
    expect(screen.getByRole('img', { name: 'Batonchik — joriy rasm' })).toHaveAttribute(
      'src',
      bar.imageUrl,
    )
    expect(screen.queryByRole('status')).toBeNull()
    expect(screen.getByLabelText('Rasmni almashtirish')).toBeEnabled()
  })

  it('lets the same file be chosen again after it was refused', async () => {
    api({ [CATEGORIES]: both, [`GET ${one(wafers.id)}`]: [200, { item: wafers }] })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')
    const input = screen.getByLabelText<HTMLInputElement>('Rasm tanlash')
    const emptied = vi.spyOn(input, 'value', 'set')

    choose('Rasm tanlash', file('notes.gif'))

    expect(screen.getByRole('alert')).toHaveTextContent('Faqat JPEG, PNG yoki WebP fayl tanlang.')
    // a browser says nothing when the file it already holds is picked once more
    expect(emptied).toHaveBeenCalledWith('')
  })

  it('sends the picture again by itself when the API was busy with others', async () => {
    const calls = api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [200, { item: wafers }],
      [IMAGE]: [
        failure(429, 'MEDIA_BUSY'),
        failure(429, 'MEDIA_BUSY'),
        [200, { product: withPhoto }],
      ],
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    choose('Rasm tanlash', file('a.jpg'))

    expect(await screen.findByRole('status')).toHaveTextContent('Rasm yangilandi.')
    expect(changes(calls)).toHaveLength(3)
  })

  it('gives up after three busy answers and says so', async () => {
    const calls = api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [200, { item: wafers }],
      [IMAGE]: failure(429, 'MEDIA_BUSY'),
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    choose('Rasm tanlash', file('a.jpg'))

    expect(await screen.findByRole('alert')).toHaveTextContent('boshqa rasmlar ishlanmoqda')
    expect(changes(calls)).toHaveLength(3)
  })

  it('does not send again what the API refused for another reason', async () => {
    const calls = api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [200, { item: wafers }],
      [IMAGE]: failure(503, 'MEDIA_UNAVAILABLE'),
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    choose('Rasm tanlash', file('a.jpg'))

    expect(await screen.findByRole('alert')).toHaveTextContent('Rasm ombori hozir ishlamayapti')
    expect(changes(calls)).toHaveLength(1)
  })

  it('starts over on the new version when the product was changed meanwhile', async () => {
    api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [
        [200, { item: wafers }],
        [200, { item: { ...wafers, version: 9, nameUz: 'Vafli (yangi)' } }],
      ],
      [IMAGE]: failure(409, 'VERSION_CONFLICT'),
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    type('Nomi — o‘zbekcha (lotin)', 'Mening nomim')
    choose('Rasm tanlash', file('a.jpg'))

    expect(await screen.findByRole('alert')).toHaveTextContent('boshqa joyda o‘zgartirilgan')
    await waitFor(() =>
      expect(screen.getByLabelText('Nomi — o‘zbekcha (lotin)')).toHaveValue('Vafli (yangi)'),
    )
  })

  it('goes back to the list when the product was deleted meanwhile', async () => {
    api({
      [CATEGORIES]: both,
      [`GET ${one(wafers.id)}`]: [200, { item: wafers }],
      [IMAGE]: failure(404, 'NOT_FOUND'),
    })
    open(`/admin/products/${wafers.id}`)
    await screen.findByRole('form')

    choose('Rasm tanlash', file('a.jpg'))

    expect(await screen.findByText(/^list/)).toHaveTextContent('"kind":"gone"')
  })

  it('has no picture section for a product that is not saved yet', async () => {
    api({ [CATEGORIES]: both })
    open('/admin/products/new')
    await screen.findByRole('form')

    expect(screen.queryByRole('region', { name: 'Rasm' })).toBeNull()
  })
})

describe('ProductEditPage — who may open it', () => {
  it('asks the API nothing for an employee and sends them home', async () => {
    const calls = api({})
    open(`/admin/products/${wafers.id}`, employee)

    expect(await screen.findByText('workspace home')).toBeInTheDocument()
    expect(calls).toEqual([])
  })
})
