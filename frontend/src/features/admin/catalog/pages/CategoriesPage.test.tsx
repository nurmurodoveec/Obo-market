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
import { chocolate, seasonal } from '../testing'
import { CategoriesPage } from './CategoriesPage'

const CATEGORIES = 'GET /api/admin/categories'
const one = (id: string) => `/api/admin/categories/${id}`

function open(signedIn = administrator) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { index: true, element: <p>workspace home</p> },
          { path: 'categories', element: <CategoriesPage /> },
          { path: 'products', element: <p>products</p> },
        ],
      },
    ],
    '/admin/categories',
  )
}
const changes = (calls: Call[]) => calls.filter((call) => call.method !== 'GET')

afterEach(() => vi.unstubAllGlobals())

describe('CategoriesPage', () => {
  it('lists the categories with their place, their products and whether the shop shows them', async () => {
    api({ [CATEGORIES]: [200, { items: [chocolate, seasonal] }] })
    open()

    const shown = await screen.findByRole('listitem', { name: 'Shokolad' })
    expect(screen.getByRole('link', { name: 'Boshqaruv' })).toHaveAttribute('href', '/admin')
    // Folded, a row says what the category is; what can be done with it comes with a tap.
    const summary = (name: string) => screen.getByRole('button', { name })
    expect(summary('Shokolad')).toHaveAccessibleDescription('Tartib: 10 · mahsulotlar: 2')
    expect(summary('Mavsumiy')).toHaveAccessibleDescription('Tartib: 20 · mahsulotlar: 0 Yashirin')
    expect(shown).toHaveAttribute('data-muted', 'false')
    expect(screen.queryByRole('button', { name: 'Tahrirlash' })).toBeNull()

    fireEvent.click(summary('Shokolad'))
    expect(within(shown).getByRole('link', { name: 'Mahsulotlarini ko‘rish' })).toHaveAttribute(
      'href',
      `/admin/products?category=${chocolate.id}`,
    )
    expect(within(shown).getByRole('button', { name: 'Tahrirlash' })).toBeInTheDocument()
    // a category with products can only be hidden
    expect(within(shown).queryByRole('button', { name: 'O‘chirish' })).toBeNull()

    const hidden = screen.getByRole('listitem', { name: 'Mavsumiy' })
    expect(hidden).toHaveAttribute('data-muted', 'true')
    fireEvent.click(summary('Mavsumiy'))
    expect(within(hidden).queryByRole('link', { name: 'Mahsulotlarini ko‘rish' })).toBeNull()
    expect(within(hidden).getByRole('button', { name: 'O‘chirish' })).toHaveAttribute(
      'data-danger',
      'true',
    )
    // One row is open at a time.
    expect(within(shown).queryByRole('button', { name: 'Tahrirlash' })).toBeNull()
    expect(summary('Shokolad')).toHaveAttribute('aria-expanded', 'false')
    // A second tap folds the row again.
    fireEvent.click(summary('Mavsumiy'))
    expect(summary('Mavsumiy')).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByRole('button', { name: 'O‘chirish' })).toBeNull()
  })

  it('ends what was begun in a row when the row is folded', async () => {
    const calls = api({ [CATEGORIES]: [200, { items: [chocolate, seasonal] }] })
    open()

    const row = await screen.findByRole('listitem', { name: 'Mavsumiy' })
    const summary = within(row).getByRole('button', { name: 'Mavsumiy' })
    fireEvent.click(summary)
    fireEvent.click(within(row).getByRole('button', { name: 'O‘chirish' }))
    expect(within(row).getByText('“Mavsumiy” kategoriyasi o‘chirilsinmi?')).toBeInTheDocument()
    fireEvent.click(summary)
    fireEvent.click(summary)
    expect(within(row).queryByText('“Mavsumiy” kategoriyasi o‘chirilsinmi?')).toBeNull()

    fireEvent.click(within(row).getByRole('button', { name: 'Tahrirlash' }))
    expect(within(row).getByRole('form')).toBeInTheDocument()
    // Opening another row folds this one, and its form with it.
    fireEvent.click(screen.getByRole('button', { name: 'Shokolad' }))
    expect(screen.queryByRole('form')).toBeNull()
    fireEvent.click(summary)
    expect(within(row).getByRole('button', { name: 'Tahrirlash' })).toBeInTheDocument()
    expect(changes(calls)).toEqual([])
  })

  it('keeps the form for a new category when a row is unfolded', async () => {
    api({ [CATEGORIES]: [200, { items: [chocolate] }] })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Kategoriya qo‘shish' }))
    fireEvent.click(screen.getByRole('button', { name: 'Shokolad' }))

    expect(screen.getByRole('form', { name: 'Yangi kategoriya' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Tahrirlash' })).toBeInTheDocument()
  })

  it('creates a category after the last one, shown in the shop', async () => {
    const created = { ...seasonal, id: '6c000000-0000-4000-8000-000000000003', nameUz: 'Pechenye' }
    const calls = api({
      [CATEGORIES]: [
        [200, { items: [chocolate, seasonal] }],
        [200, { items: [chocolate, seasonal, created] }],
      ],
      'POST /api/admin/categories': [201, { item: created }],
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Kategoriya qo‘shish' }))
    const form = screen.getByRole('form', { name: 'Yangi kategoriya' })
    expect(within(form).getByLabelText('Tartib raqami')).toHaveValue(30)
    expect(within(form).getByLabelText('Do‘konda ko‘rinadi')).toBeChecked()
    expect(within(form).getByLabelText('Nomi — o‘zbekcha (lotin)')).toBeRequired()
    fireEvent.change(within(form).getByLabelText('Nomi — o‘zbekcha (lotin)'), {
      target: { value: '  Pechenye ' },
    })
    fireEvent.change(within(form).getByLabelText('Nomi — ruscha'), {
      target: { value: 'Печенье' },
    })
    fireEvent.click(within(form).getByRole('button', { name: 'Saqlash' }))

    expect(await screen.findByRole('listitem', { name: 'Pechenye' })).toBeInTheDocument()
    expect(screen.queryByRole('form')).toBeNull()
    expect(changes(calls)).toEqual([
      {
        method: 'POST',
        path: '/api/admin/categories',
        csrf: CSRF,
        body: {
          nameRu: 'Печенье',
          nameUz: 'Pechenye',
          nameUzc: null,
          nameEn: null,
          sortOrder: 30,
          active: true,
        },
      },
    ])
  })

  it('starts the first category at ten', async () => {
    api({ [CATEGORIES]: [200, { items: [] }] })
    open()

    expect(await screen.findByText('Hali kategoriya yo‘q.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Kategoriya qo‘shish' }))
    expect(screen.getByLabelText('Tartib raqami')).toHaveValue(10)
    expect(screen.queryByText('Hali kategoriya yo‘q.')).toBeNull()
  })

  it('changes a category on the version it showed', async () => {
    const calls = api({
      [CATEGORIES]: [200, { items: [chocolate, seasonal] }],
      [`PATCH ${one(chocolate.id)}`]: [200, { item: { ...chocolate, version: 3, active: false } }],
    })
    open()

    const row = await screen.findByRole('listitem', { name: 'Shokolad' })
    fireEvent.click(within(row).getByRole('button', { name: 'Shokolad' }))
    fireEvent.click(within(row).getByRole('button', { name: 'Tahrirlash' }))
    const form = screen.getByRole('form', { name: 'Kategoriyani tahrirlash' })
    expect(within(form).getByLabelText('Nomi — o‘zbekcha (lotin)')).toHaveValue('Shokolad')
    expect(within(form).getByLabelText('Nomi — inglizcha')).toHaveValue('Chocolate')
    expect(within(form).getByLabelText('Tartib raqami')).toHaveValue(10)
    fireEvent.change(within(form).getByLabelText('Tartib raqami'), { target: { value: '5' } })
    fireEvent.change(within(form).getByLabelText('Nomi — inglizcha'), { target: { value: '' } })
    fireEvent.click(within(form).getByLabelText('Do‘konda ko‘rinadi'))
    fireEvent.click(within(form).getByRole('button', { name: 'Saqlash' }))

    await waitFor(() => expect(screen.queryByRole('form')).toBeNull())
    expect(changes(calls)).toEqual([
      {
        method: 'PATCH',
        path: one(chocolate.id),
        csrf: CSRF,
        body: {
          version: 2,
          nameRu: 'Шоколад',
          nameUz: 'Shokolad',
          nameUzc: null,
          nameEn: null,
          sortOrder: 5,
          active: false,
        },
      },
    ])
  })

  it('does not insist on an Uzbek name for a category stored without one', async () => {
    api({ [CATEGORIES]: [200, { items: [{ ...chocolate, nameUz: '' }] }] })
    open()

    const row = await screen.findByRole('listitem', { name: 'Шоколад' })
    fireEvent.click(within(row).getByRole('button', { name: 'Шоколад' }))
    fireEvent.click(within(row).getByRole('button', { name: 'Tahrirlash' }))
    expect(screen.getByLabelText('Nomi — o‘zbekcha (lotin)')).not.toBeRequired()
  })

  it('keeps the form open and says why when the API refuses the names', async () => {
    api({
      [CATEGORIES]: [200, { items: [chocolate] }],
      [`PATCH ${one(chocolate.id)}`]: failure(400, 'UZ_NAME_REQUIRED'),
    })
    open()

    const row = await screen.findByRole('listitem', { name: 'Shokolad' })
    fireEvent.click(within(row).getByRole('button', { name: 'Shokolad' }))
    fireEvent.click(within(row).getByRole('button', { name: 'Tahrirlash' }))
    fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('O‘zbekcha (lotin) nom kerak')
    expect(screen.getByRole('form', { name: 'Kategoriyani tahrirlash' })).toBeInTheDocument()
  })

  it('closes a form filled in on a version that is gone, and says so', async () => {
    api({
      [CATEGORIES]: [
        [200, { items: [chocolate] }],
        [200, { items: [{ ...chocolate, version: 3, nameUz: 'Shokoladlar' }] }],
      ],
      [`PATCH ${one(chocolate.id)}`]: failure(409, 'VERSION_CONFLICT'),
    })
    open()

    const row = await screen.findByRole('listitem', { name: 'Shokolad' })
    fireEvent.click(within(row).getByRole('button', { name: 'Shokolad' }))
    fireEvent.click(within(row).getByRole('button', { name: 'Tahrirlash' }))
    fireEvent.click(screen.getByRole('button', { name: 'Saqlash' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('boshqa joyda o‘zgartirilgan')
    expect(screen.queryByRole('form')).toBeNull()
    expect(await screen.findByRole('listitem', { name: 'Shokoladlar' })).toBeInTheDocument()
  })

  it('deletes an empty category only after asking', async () => {
    const calls = api({
      [CATEGORIES]: [
        [200, { items: [chocolate, seasonal] }],
        [200, { items: [chocolate] }],
      ],
      [`DELETE ${one(seasonal.id)}`]: [200, { ok: true }],
    })
    open()

    const row = await screen.findByRole('listitem', { name: 'Mavsumiy' })
    fireEvent.click(within(row).getByRole('button', { name: 'Mavsumiy' }))
    fireEvent.click(within(row).getByRole('button', { name: 'O‘chirish' }))
    expect(within(row).getByText('“Mavsumiy” kategoriyasi o‘chirilsinmi?')).toBeInTheDocument()
    expect(changes(calls)).toEqual([])

    fireEvent.click(within(row).getByRole('button', { name: 'Bekor qilish' }))
    expect(within(row).queryByText('“Mavsumiy” kategoriyasi o‘chirilsinmi?')).toBeNull()
    expect(changes(calls)).toEqual([])

    fireEvent.click(within(row).getByRole('button', { name: 'O‘chirish' }))
    fireEvent.click(within(row).getByRole('button', { name: 'Ha, o‘chirish' }))

    await waitFor(() => expect(screen.queryByRole('listitem', { name: 'Mavsumiy' })).toBeNull())
    expect(changes(calls)).toEqual([
      { method: 'DELETE', path: one(seasonal.id), csrf: CSRF, body: { version: 6 } },
    ])
  })

  it('says why a category could not be deleted', async () => {
    api({
      [CATEGORIES]: [200, { items: [seasonal] }],
      [`DELETE ${one(seasonal.id)}`]: failure(409, 'CATEGORY_IN_USE'),
    })
    open()

    const row = await screen.findByRole('listitem', { name: 'Mavsumiy' })
    fireEvent.click(within(row).getByRole('button', { name: 'Mavsumiy' }))
    fireEvent.click(within(row).getByRole('button', { name: 'O‘chirish' }))
    fireEvent.click(within(row).getByRole('button', { name: 'Ha, o‘chirish' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Bu kategoriyada mahsulotlar bor')
    expect(screen.queryByText('“Mavsumiy” kategoriyasi o‘chirilsinmi?')).toBeNull()
  })

  it('asks the API nothing for an employee and sends them home', async () => {
    const calls = api({})
    open(employee)

    expect(await screen.findByText('workspace home')).toBeInTheDocument()
    expect(calls).toEqual([])
  })
})
