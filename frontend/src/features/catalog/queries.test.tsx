import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { sessionKey } from '@/features/auth/session'
import { ApiError } from '@/shared/api/http'
import { useProduct, useProducts } from './queries'

const ID = '5b000000-0000-4000-8000-000000000001'
const item = (boxPrice: string) => ({
  id: ID,
  sku: 'CH-1',
  barcode: null,
  categoryId: '5a000000-0000-4000-8000-000000000001',
  nameRu: 'Шоколад',
  nameUz: 'Shokolad',
  descriptionRu: null,
  descriptionUz: null,
  packType: 'B',
  piecesPerBox: 60,
  blocksPerBox: null,
  piecesPerBlock: null,
  imageUrl: null,
  pricing: {
    currency: 'UZS',
    prices: [{ unit: 'BOX', priceUzs: boxPrice }],
    informationalPiecePriceUzs: '200',
  },
})
const sessionOf = (patch: Record<string, unknown> = {}) => ({
  user: {
    id: '5c000000-0000-4000-8000-000000000001',
    role: 'CUSTOMER',
    login: null,
    phone: '+998901234567',
    enabled: true,
    mustChangePassword: false,
    employeeId: null,
    customerId: '5d000000-0000-4000-8000-000000000001',
    displayName: 'Ulgurji mijoz',
    wholesaleApproved: true,
    ...patch,
  },
  csrfToken: 'c'.repeat(43),
  expiresAt: '2026-12-28T20:00:00.000Z',
})

type Answer = { status?: number; body: unknown } | Promise<never>
const RETAIL = '16000'
const OWN = '9000'

/** An API that answers each address as `answers` says and remembers what was asked, in order. */
function api(answers: { session: () => Answer; ownPrices?: () => Answer }) {
  const asked: string[] = []
  const reply = (answer: Answer) =>
    answer instanceof Promise
      ? answer
      : Promise.resolve(new Response(JSON.stringify(answer.body), { status: answer.status ?? 200 }))
  const product = (price: string, path: string) =>
    path.includes(ID)
      ? { body: { item: item(price) } }
      : {
          body: {
            items: [item(price)],
            pagination: { page: 1, limit: 24, total: 1, totalPages: 1 },
          },
        }
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof fetch>((input) => {
      const url = new URL(input instanceof Request ? input.url : input.toString(), 'http://shop')
      asked.push(url.pathname)
      if (url.pathname === '/api/auth/session') return reply(answers.session())
      if (url.pathname.startsWith('/api/catalog/products')) {
        return reply(answers.ownPrices?.() ?? product(OWN, url.pathname))
      }
      if (url.pathname.startsWith('/api/products')) return reply(product(RETAIL, url.pathname))
      return reply({ status: 404, body: { error: { code: 'NOT_FOUND' } } })
    }),
  )
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  )
  return {
    asked,
    client,
    wrapper,
    catalogAsked: () => asked.filter((path) => !path.includes('/auth/')),
  }
}
const signedOut = () => ({ status: 401, body: { error: { code: 'UNAUTHENTICATED' } } })
const boxPrice = (product: { pricing: { prices: { priceUzs: string }[] } } | undefined) =>
  product?.pricing.prices[0]?.priceUzs

afterEach(() => vi.unstubAllGlobals())

describe('whose prices the shop reads', () => {
  it('reads the public catalog for a guest', async () => {
    const { wrapper, catalogAsked } = api({ session: signedOut })

    const product = renderHook(() => useProduct(ID), { wrapper })
    const page = renderHook(() => useProducts({}), { wrapper })

    await waitFor(() => expect(boxPrice(product.result.current.data)).toBe(RETAIL))
    await waitFor(() => expect(boxPrice(page.result.current.data?.items[0])).toBe(RETAIL))
    expect(catalogAsked().sort()).toEqual(['/api/products', `/api/products/${ID}`])
  })

  it('reads the catalog at their own prices for whoever is signed in', async () => {
    const { wrapper, catalogAsked } = api({ session: () => ({ body: sessionOf() }) })

    const product = renderHook(() => useProduct(ID), { wrapper })
    const page = renderHook(() => useProducts({ query: 'shok', page: 2 }), { wrapper })

    await waitFor(() => expect(boxPrice(product.result.current.data)).toBe(OWN))
    await waitFor(() => expect(boxPrice(page.result.current.data?.items[0])).toBe(OWN))
    expect(catalogAsked().sort()).toEqual(['/api/catalog/products', `/api/catalog/products/${ID}`])
  })

  it.each([
    ['an employee', { role: 'EMPLOYEE', customerId: null, wholesaleApproved: false }],
    ['a customer who is not approved', { wholesaleApproved: false }],
  ])('asks the same address for %s; the API decides the prices', async (_who, patch) => {
    const { wrapper, catalogAsked } = api({ session: () => ({ body: sessionOf(patch) }) })

    const product = renderHook(() => useProduct(ID), { wrapper })

    await waitFor(() => expect(product.result.current.isSuccess).toBe(true))
    expect(catalogAsked()).toEqual([`/api/catalog/products/${ID}`])
  })

  it('asks nothing until it is known whether anyone is signed in', async () => {
    let answerSession: (response: Response) => void = () => undefined
    const { wrapper, asked } = api({
      session: () =>
        new Promise<Response>((resolve) => (answerSession = resolve)) as unknown as Promise<never>,
    })

    const product = renderHook(() => useProduct(ID), { wrapper })

    await waitFor(() => expect(asked).toEqual(['/api/auth/session']))
    expect(product.result.current.isPending).toBe(true)

    answerSession(new Response(JSON.stringify(sessionOf()), { status: 200 }))

    await waitFor(() => expect(boxPrice(product.result.current.data)).toBe(OWN))
    expect(asked).toEqual(['/api/auth/session', `/api/catalog/products/${ID}`])
  })

  it('reads the public catalog for a user who must first change a temporary password', async () => {
    const { wrapper, catalogAsked } = api({
      session: () => ({ body: sessionOf({ mustChangePassword: true }) }),
    })

    const product = renderHook(() => useProduct(ID), { wrapper })

    await waitFor(() => expect(boxPrice(product.result.current.data)).toBe(RETAIL))
    expect(catalogAsked()).toEqual([`/api/products/${ID}`])
  })

  it('shows the public catalog and asks who is signed in again when the session has ended', async () => {
    let live = true
    const { wrapper, asked } = api({
      session: () => (live ? { body: sessionOf() } : signedOut()),
      ownPrices: () => {
        live = false
        return signedOut()
      },
    })

    const product = renderHook(() => useProduct(ID), { wrapper })

    await waitFor(() => expect(boxPrice(product.result.current.data)).toBe(RETAIL))
    // Asked who is signed in a second time, and never the own-price address again.
    await waitFor(() =>
      expect(asked.filter((path) => path === '/api/auth/session')).toHaveLength(2),
    )
    expect(asked.filter((path) => path.startsWith('/api/catalog/'))).toHaveLength(1)
    expect(asked.at(-1)).toBe(`/api/products/${ID}`)
    expect(product.result.current.isError).toBe(false)
  })

  it('reads the prices again when someone signs in, and again when they sign out', async () => {
    const { wrapper, client, catalogAsked } = api({ session: signedOut })
    const product = renderHook(() => useProduct(ID), { wrapper })
    await waitFor(() => expect(boxPrice(product.result.current.data)).toBe(RETAIL))

    // What signing in does: the session this browser holds is replaced.
    act(() => client.setQueryData(sessionKey, sessionOf()))
    await waitFor(() => expect(boxPrice(product.result.current.data)).toBe(OWN))

    act(() => client.setQueryData(sessionKey, null))
    await waitFor(() => expect(boxPrice(product.result.current.data)).toBe(RETAIL))
    // The public catalog, then the own-price address once; what a guest sees may be read anew.
    expect(catalogAsked().slice(0, 2)).toEqual([
      `/api/products/${ID}`,
      `/api/catalog/products/${ID}`,
    ])
    expect(
      catalogAsked()
        .slice(2)
        .every((path) => path === `/api/products/${ID}`),
    ).toBe(true)
  })

  it('does not hide any other refusal behind the public catalog', async () => {
    const { wrapper, catalogAsked } = api({
      session: () => ({ body: sessionOf() }),
      ownPrices: () => ({ status: 404, body: { error: { code: 'NOT_FOUND' } } }),
    })

    const product = renderHook(() => useProduct(ID), { wrapper })

    await waitFor(() => expect(product.result.current.isError).toBe(true))
    expect(product.result.current.error).toBeInstanceOf(ApiError)
    expect((product.result.current.error as ApiError).status).toBe(404)
    expect(catalogAsked()).toEqual([`/api/catalog/products/${ID}`])
  })
})
