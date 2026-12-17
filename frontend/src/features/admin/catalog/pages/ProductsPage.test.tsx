import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Outlet } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  administrator,
  api,
  employee,
  failure,
  pageOf,
  sessionOf,
  show,
} from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { bar, chocolate, seasonal, unpriced, wafers } from '../testing'
import { ProductsPage } from './ProductsPage'

const PRODUCTS = 'GET /api/admin/products'
const CATEGORIES = 'GET /api/admin/categories'
const categories = [200, { items: [chocolate, seasonal] }] as const

function open(path = '/admin/products', signedIn = administrator, state?: unknown) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  const router = show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { index: true, element: <p>workspace home</p> },
          { path: 'products', element: <ProductsPage /> },
          { path: 'products/:id', element: <p>product form</p> },
        ],
      },
    ],
    path,
  )
  if (state !== undefined) void router.navigate(path, { state, replace: true })
  return router
}

afterEach(() => vi.unstubAllGlobals())

describe('ProductsPage', () => {
  it('lists every product with its packaging and both price lists', async () => {
    const calls = api({ [PRODUCTS]: [200, pageOf([bar, wafers])], [CATEGORIES]: categories })
    open()

    const archived = await screen.findByRole('listitem', { name: 'Batonchik' })
    expect(within(archived).getByText('CH-001 · Shokolad · 12 blok × 60 dona')).toBeInTheDocument()
    expect(within(archived).getByText('Arxivda')).toBeInTheDocument()
    expect(
      within(archived).getByText('190 000 so‘m / quti · 16 000 so‘m / blok'),
    ).toBeInTheDocument()
    expect(
      within(archived).getByText('180 000 so‘m / quti · 15 500 so‘m / blok'),
    ).toBeInTheDocument()
    expect(archived.querySelector('img')).toHaveAttribute('src', bar.imageUrl)

    const onSale = screen.getByRole('listitem', { name: 'Vafli' })
    expect(within(onSale).getByText('WF-001 · Shokolad · qutida 60 dona')).toBeInTheDocument()
    expect(within(onSale).getByText('16 000 so‘m / quti · 300 so‘m / dona')).toBeInTheDocument()
    expect(within(onSale).getByText('15 000 so‘m / quti')).toBeInTheDocument()
    expect(within(onSale).queryByText('Arxivda')).toBeNull()
    // no photo, no empty frame
    expect(onSale.querySelector('img')).toBeNull()
    expect(within(onSale).getByRole('link', { name: 'Tahrirlash' })).toHaveAttribute(
      'href',
      `/admin/products/${wafers.id}`,
    )
    expect(screen.getByText('Mahsulotlar: 2')).toBeInTheDocument()
    expect(calls.find((call) => call.path.startsWith('/api/admin/products'))?.path).toBe(
      '/api/admin/products?page=1&limit=24',
    )
  })

  it('shows an archived product that was stored without prices', async () => {
    api({ [PRODUCTS]: [200, pageOf([unpriced])], [CATEGORIES]: categories })
    open()

    const row = await screen.findByRole('listitem', { name: 'Eski mahsulot' })
    expect(within(row).getAllByText('narx qo‘yilmagan')).toHaveLength(2)
  })

  it('reads its filter from the address and asks the API for exactly that', async () => {
    const calls = api({ [PRODUCTS]: [200, pageOf([wafers])], [CATEGORIES]: categories })
    open(`/admin/products?q=vafli&category=${chocolate.id}&active=true&page=2`)

    await screen.findByRole('listitem', { name: 'Vafli' })
    expect(calls.find((call) => call.path.startsWith('/api/admin/products'))?.path).toBe(
      `/api/admin/products?page=2&limit=24&query=vafli&category=${chocolate.id}&active=true`,
    )
    expect(screen.getByRole('searchbox')).toHaveValue('vafli')
    expect(screen.getByRole('combobox', { name: 'Kategoriya' })).toHaveValue(chocolate.id)
    expect(screen.getByRole('radio', { name: 'Sotuvda' })).toBeChecked()
  })

  it('ignores what the address should not hold', async () => {
    const calls = api({ [PRODUCTS]: [200, pageOf([])], [CATEGORIES]: categories })
    open('/admin/products?category=everything&active=maybe&page=-3')

    expect(await screen.findByText('Bunday mahsulot topilmadi.')).toBeInTheDocument()
    expect(calls.find((call) => call.path.startsWith('/api/admin/products'))?.path).toBe(
      '/api/admin/products?page=1&limit=24',
    )
    expect(screen.getByRole('radio', { name: 'Hammasi' })).toBeChecked()
  })

  it('puts a changed filter into the address and starts again at the first page', async () => {
    api({ [PRODUCTS]: [200, pageOf([wafers])], [CATEGORIES]: categories })
    const router = open('/admin/products?page=3')
    await screen.findByRole('listitem', { name: 'Vafli' })

    fireEvent.click(screen.getByRole('radio', { name: 'Arxivda' }))
    await waitFor(() => expect(router.state.location.search).toBe('?active=false'))

    fireEvent.change(screen.getByRole('combobox', { name: 'Kategoriya' }), {
      target: { value: seasonal.id },
    })
    await waitFor(() =>
      expect(router.state.location.search).toBe(`?category=${seasonal.id}&active=false`),
    )

    fireEvent.change(screen.getByRole('searchbox'), { target: { value: '  WF-0 ' } })
    fireEvent.submit(screen.getByRole('search'))
    await waitFor(() =>
      expect(router.state.location.search).toBe(`?q=WF-0&category=${seasonal.id}&active=false`),
    )

    fireEvent.change(screen.getByRole('combobox', { name: 'Kategoriya' }), {
      target: { value: '' },
    })
    await waitFor(() => expect(router.state.location.search).toBe('?q=WF-0&active=false'))
  })

  it('names a hidden category as hidden where one is chosen', async () => {
    api({ [PRODUCTS]: [200, pageOf([])], [CATEGORIES]: categories })
    open()

    expect(await screen.findByRole('option', { name: 'Mavsumiy (yashirin)' })).toBeInTheDocument()
    expect(screen.getByRole('option', { name: 'Shokolad' })).toBeInTheDocument()
    expect(screen.getByRole('option', { name: 'Barcha kategoriyalar' })).toBeInTheDocument()
  })

  it('turns the pages', async () => {
    const calls = api({
      [PRODUCTS]: [
        200,
        { items: [wafers], pagination: { page: 2, limit: 24, total: 60, totalPages: 3 } },
      ],
      [CATEGORIES]: categories,
    })
    const router = open('/admin/products?page=2&active=true')
    await screen.findByRole('listitem', { name: 'Vafli' })

    expect(screen.getByText('2 / 3')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Keyingi' }))
    await waitFor(() => expect(router.state.location.search).toBe('?active=true&page=3'))
    await waitFor(() =>
      expect(calls.at(-1)?.path).toBe('/api/admin/products?page=3&limit=24&active=true'),
    )
    fireEvent.click(screen.getByRole('button', { name: 'Oldingi' }))
    await waitFor(() => expect(router.state.location.search).toBe('?active=true&page=2'))
  })

  it('opens the form carrying the list it came from', async () => {
    api({ [PRODUCTS]: [200, pageOf([wafers])], [CATEGORIES]: categories })
    const router = open('/admin/products?active=true')
    const row = await screen.findByRole('listitem', { name: 'Vafli' })

    expect(screen.getByRole('link', { name: 'Mahsulot qo‘shish' })).toHaveAttribute(
      'href',
      '/admin/products/new',
    )
    fireEvent.click(within(row).getByRole('link', { name: 'Tahrirlash' }))

    expect(await screen.findByText('product form')).toBeInTheDocument()
    expect(router.state.location.state).toEqual({ from: '?active=true' })
  })

  it('says what the form did before it came back', async () => {
    api({ [PRODUCTS]: [200, pageOf([wafers])], [CATEGORIES]: categories })
    open('/admin/products', administrator, { outcome: { kind: 'saved', name: 'Vafli' } })

    expect(await screen.findByRole('status')).toHaveTextContent('Saqlandi: Vafli')
  })

  it('says nothing for a navigation state it does not know', async () => {
    api({ [PRODUCTS]: [200, pageOf([wafers])], [CATEGORIES]: categories })
    const state = { outcome: { kind: 'exploded', name: 'Vafli' } }
    const router = open('/admin/products', administrator, state)

    await screen.findByRole('listitem', { name: 'Vafli' })
    await waitFor(() => expect(router.state.location.state).toEqual(state))
    expect(screen.queryByRole('status')).toBeNull()
    expect(screen.getByRole('listitem', { name: 'Vafli' })).toBeInTheDocument()
  })

  it('offers to try again when the list cannot be read', async () => {
    api({
      [PRODUCTS]: [failure(500, 'INTERNAL_ERROR'), [200, pageOf([wafers])]],
      [CATEGORIES]: categories,
    })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Qayta urinish' }))
    expect(await screen.findByRole('listitem', { name: 'Vafli' })).toBeInTheDocument()
  })

  it('asks again by itself when the catalog was only busy', async () => {
    const calls = api({
      [PRODUCTS]: [failure(409, 'CATALOG_BUSY'), [200, pageOf([wafers])]],
      [CATEGORIES]: categories,
    })
    open()

    expect(await screen.findByRole('listitem', { name: 'Vafli' })).toBeInTheDocument()
    expect(calls.filter((call) => call.path.startsWith('/api/admin/products'))).toHaveLength(2)
  })

  it('asks the API nothing for an employee and sends them home', async () => {
    const calls = api({})
    open('/admin/products', employee)

    expect(await screen.findByText('workspace home')).toBeInTheDocument()
    expect(calls).toEqual([])
  })
})
