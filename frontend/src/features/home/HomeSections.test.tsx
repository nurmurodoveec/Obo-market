import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, within } from '@testing-library/react'
import type { ReactNode } from 'react'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Product } from '@/features/catalog/model'
import { I18nProvider } from '@/shared/i18n/I18nProvider'
import { Benefits, HowItWorks, SeasonPicks, StoreEntry } from './HomeSections'

const product = (n: number, patch: Partial<Product> = {}): Product => ({
  id: `5b000000-0000-4000-8000-00000000000${n}`,
  sku: `CH-00${n}`,
  barcode: null,
  categoryId: '5a000000-0000-4000-8000-000000000001',
  nameRu: `Шоколад ${n}`,
  nameUz: `Shokolad ${n}`,
  nameUzc: null,
  nameEn: null,
  descriptionRu: null,
  descriptionUz: null,
  packType: 'A',
  piecesPerBox: 720,
  blocksPerBox: 12,
  piecesPerBlock: 60,
  imageUrl: `/api/media/photo-${n}.webp`,
  pricing: {
    currency: 'UZS',
    prices: [
      { unit: 'BOX', priceUzs: String(190000 * n) },
      { unit: 'BLOCK', priceUzs: '16000' },
    ],
    informationalPiecePriceUzs: '270',
  },
  ...patch,
})
const user = {
  id: '5c000000-0000-4000-8000-000000000001',
  role: 'CUSTOMER',
  login: null,
  phone: '+998901234567',
  enabled: true,
  mustChangePassword: false,
  employeeId: null,
  customerId: '3d8c88ec-d781-46d5-9f2b-bf171ea1a14e',
  displayName: 'Aziz Karimov',
  wholesaleApproved: false,
}

function show(ui: ReactNode, signedIn?: Partial<typeof user>) {
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof fetch>(() =>
      Promise.resolve(
        signedIn
          ? new Response(
              JSON.stringify({
                user: { ...user, ...signedIn },
                csrfToken: 'c'.repeat(43),
                expiresAt: '2026-12-15T20:28:23.706Z',
              }),
              { status: 200 },
            )
          : new Response(JSON.stringify({ error: { code: 'UNAUTHENTICATED' } }), { status: 401 }),
      ),
    ),
  )
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <I18nProvider>
        <MemoryRouter>{ui}</MemoryRouter>
      </I18nProvider>
    </QueryClientProvider>,
  )
}

const picks = (
  <SeasonPicks
    title="Qish tanlovi"
    text="Har kuni so‘raladigan shirinliklar."
    light={['#3b5bff', '#7a2cff']}
    picks={[product(1), product(2), product(3, { imageUrl: null })]}
    photos={['/api/media/photo-1.webp', '/api/media/photo-2.webp']}
  />
)
const REGISTER = /рўйхатдан|ro‘yxatdan|регистрац|зарегистр|register|sign up/i
const WHOLESALE = /улгуржи нархлар билан|ulgurji narxlar bilan|оптовым ценам|wholesale prices/i

afterEach(() => vi.unstubAllGlobals())

describe('SeasonPicks', () => {
  it('puts the season’s products forward with their pack and box price', async () => {
    show(picks)

    const links = screen
      .getAllByRole('link')
      .filter((link) => link.getAttribute('href')?.startsWith('/product/'))
    expect(links.map((link) => link.getAttribute('href'))).toEqual([
      '/product/5b000000-0000-4000-8000-000000000001',
      '/product/5b000000-0000-4000-8000-000000000002',
      '/product/5b000000-0000-4000-8000-000000000003',
    ])
    expect(within(links[1]!).getByText(/380\s000/)).toBeInTheDocument()
    expect(within(links[1]!).getByText(/12 .* 60/)).toBeInTheDocument()
    // A product without a photo gets no broken image.
    expect(links[2]!.querySelector('img')).toBeNull()
    expect(links[2]!.children).toHaveLength(1)
    expect(links[0]!.querySelector('img')).toHaveAttribute('src', '/api/media/photo-1.webp')
    expect(screen.getByText('Qish tanlovi')).toBeInTheDocument()
    expect(await screen.findByText(WHOLESALE)).toBeInTheDocument()
  })

  it('invites a guest to register for wholesale prices', async () => {
    show(picks)

    expect(await screen.findByRole('link', { name: REGISTER })).toHaveAttribute('href', '/register')
  })

  it('tells a customer who is not approved yet that approval is pending, without a register link', async () => {
    show(picks, {})

    expect(await screen.findByText(WHOLESALE)).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: REGISTER })).toBeNull()
    expect(
      screen.getByText(/ҳисобингиз бор|hisobingiz bor|аккаунт уже есть|you have an account/i),
    ).toBeInTheDocument()
  })

  it('says nothing about wholesale to a customer who already has those prices', async () => {
    show(picks, { wholesaleApproved: true })

    await screen.findAllByRole('link')
    await new Promise((resolve) => setTimeout(resolve, 30))
    expect(screen.queryByText(WHOLESALE)).toBeNull()
  })

  it('shows placeholders of the right shape while the catalog is loading', () => {
    show(<SeasonPicks title="t" text="x" light={['#000', '#000']} picks={undefined} photos={[]} />)

    expect(
      screen
        .getAllByRole('link')
        .filter((link) => link.getAttribute('href')?.startsWith('/product/')),
    ).toHaveLength(0)
  })
})

describe('the explanatory sections', () => {
  it('lists three steps in order and four benefits', () => {
    show(
      <>
        <HowItWorks />
        <Benefits />
      </>,
    )

    const steps = within(screen.getByRole('list')).getAllByRole('listitem')
    expect(steps).toHaveLength(3)
    expect(steps.map((step) => step.querySelector('[aria-hidden]')?.textContent)).toEqual([
      '01',
      '02',
      '03',
    ])
    expect(screen.getAllByRole('heading', { level: 3 })).toHaveLength(3 + 4)
  })

  it('offers a QR code that opens the shop and says it is not for paying', () => {
    show(<StoreEntry />)

    const qr = screen.getByRole('img')
    expect(qr.querySelector('path')?.getAttribute('d')).toMatch(/^M4 4h1v1h-1z/)
    expect(qr.getAttribute('viewBox')).toBe('0 0 33 33')
    expect(screen.getByRole('link', { name: 'obo.markets' })).toHaveAttribute(
      'href',
      'https://obo.markets',
    )
    expect(
      screen.getByText(/тўлов QR|to‘lov QR|платёжный QR|not a payment QR/i),
    ).toBeInTheDocument()
  })
})
