import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { I18nProvider } from '@/shared/i18n/I18nProvider'
import { productSchema } from '../model'
import { ProductCard } from './ProductCard'

const product = productSchema.parse({
  id: '00a2a2a1-2931-4888-825e-b3ce2a62171f',
  sku: 'YW60 YURAK',
  barcode: null,
  categoryId: 'd727d287-53fa-4f0b-b776-5fbe9c08b016',
  nameRu: 'Jelly Lollipop',
  nameUz: 'Jelly Lollipop, yurak',
  descriptionRu: null,
  descriptionUz: null,
  packType: 'A',
  piecesPerBox: 270,
  blocksPerBox: 9,
  piecesPerBlock: 30,
  imageUrl: null,
  pricing: {
    currency: 'UZS',
    prices: [
      { unit: 'BOX', priceUzs: '486000' },
      { unit: 'BLOCK', priceUzs: '54000' },
    ],
    informationalPiecePriceUzs: '1800',
  },
})

function renderCard() {
  return render(
    <MemoryRouter>
      <I18nProvider initialLang="uz">
        <ProductCard product={product} />
      </I18nProvider>
    </MemoryRouter>,
  )
}

describe('ProductCard', () => {
  it('shows the name, pack and box price', () => {
    renderCard()
    expect(screen.getByText('Jelly Lollipop, yurak')).toBeInTheDocument()
    expect(screen.getByText('Qutida 9 blok × 30 dona')).toBeInTheDocument()
    expect(screen.getByText(/486 000 so‘m/)).toBeInTheDocument()
  })

  it('switches the price when another sale unit is chosen', () => {
    renderCard()
    fireEvent.click(screen.getByRole('button', { name: 'blok' }))
    expect(screen.getByText(/54 000 so‘m/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'blok' })).toHaveAttribute('aria-pressed', 'true')
  })
})
