import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { I18nProvider } from '@/shared/i18n/I18nProvider'
import { HomePage } from './HomePage'

const CATEGORY = '5a000000-0000-4000-8000-000000000001'
const OTHER_CATEGORY = '5a000000-0000-4000-8000-000000000002'
const hex = (n: number) => n.toString(16).padStart(2, '0')
const product = (n: number, imageUrl: string | null = null) => ({
  id: `5b000000-0000-4000-8000-0000000000${hex(n)}`,
  sku: `SKU-${n}`,
  barcode: null,
  categoryId: n % 2 ? CATEGORY : OTHER_CATEGORY,
  nameRu: `Товар ${n}`,
  nameUz: `Tovar ${n}`,
  descriptionRu: null,
  descriptionUz: null,
  packType: 'B',
  piecesPerBox: 12,
  blocksPerBox: null,
  piecesPerBlock: null,
  imageUrl,
  pricing: {
    currency: 'UZS',
    prices: [{ unit: 'BOX', priceUzs: String(100000 + n) }],
    informationalPiecePriceUzs: '8333',
  },
})
const categories = [
  { id: CATEGORY, nameRu: 'Шоколад', nameUz: 'Shokolad', sortOrder: 0 },
  { id: OTHER_CATEGORY, nameRu: 'Печенье', nameUz: 'Pechenye', sortOrder: 1 },
]

function show(items: ReturnType<typeof product>[]) {
  const answer = (body: unknown, status = 200) =>
    Promise.resolve(new Response(JSON.stringify(body), { status }))
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof fetch>((input) => {
      const url = input instanceof Request ? input.url : input.toString()
      if (url.includes('/api/categories')) return answer({ items: categories })
      if (url.includes('/api/products')) {
        return answer({
          items,
          pagination: { page: 1, limit: 60, total: items.length, totalPages: 1 },
        })
      }
      return answer({ error: { code: 'UNAUTHENTICATED' } }, 401)
    }),
  )
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <I18nProvider initialLang="uz">
        <MemoryRouter>
          <HomePage />
        </MemoryRouter>
      </I18nProvider>
    </QueryClientProvider>,
  )
}
const productLinks = (within_: HTMLElement) =>
  within(within_)
    .getAllByRole('link')
    .map((link) => link.getAttribute('href'))
    .filter((href) => href?.startsWith('/product/'))

afterEach(() => vi.unstubAllGlobals())

describe('HomePage', () => {
  it('puts the first four products forward and lists the following ones once', async () => {
    show(Array.from({ length: 20 }, (_, n) => product(n + 1)))

    const picks = await screen.findByRole('region', { name: 'Mavsum tanlovi' })
    await within(picks).findByText('Tovar 1')
    expect(new Set(productLinks(picks))).toEqual(
      new Set([1, 2, 3, 4].map((n) => `/product/5b000000-0000-4000-8000-0000000000${hex(n)}`)),
    )

    const featured = screen.getByRole('region', { name: 'Tavsiya etilgan tovarlar' })
    const listed = new Set(productLinks(featured))
    expect(listed).toEqual(
      new Set(
        Array.from(
          { length: 12 },
          (_, n) => `/product/5b000000-0000-4000-8000-0000000000${hex(n + 5)}`,
        ),
      ),
    )
  })

  it('leaves the featured list out when a small catalog has nothing left for it', async () => {
    show([product(1), product(2), product(3)])

    const picks = await screen.findByRole('region', { name: 'Mavsum tanlovi' })
    await within(picks).findByText('Tovar 3')
    expect(screen.queryByRole('region', { name: 'Tavsiya etilgan tovarlar' })).toBeNull()
    // The rest of the page does not depend on the catalog.
    expect(screen.getByRole('heading', { name: 'Tanlovdan — buyurtmagacha.' })).toBeInTheDocument()
    expect(screen.getByRole('img', { name: 'Do‘konni telefoningizda oching' })).toBeInTheDocument()
  })

  it('shows a category with the photo of one of its own products, and plainly without one', async () => {
    show([product(1, '/api/media/one.webp'), product(3, '/api/media/three.webp'), product(2)])

    const chocolate = await screen.findByRole('link', { name: 'Shokolad' })
    await vi.waitFor(() =>
      expect(chocolate.querySelector('img')).toHaveAttribute('src', '/api/media/one.webp'),
    )
    expect(screen.getByRole('link', { name: 'Pechenye' }).querySelector('img')).toBeNull()
  })
})
