import { describe, expect, it } from 'vitest'
import { productSchema, type Product } from './model'
import { localizedName, priceOf, resolveUnit, sellableUnits } from './pack'

const typeA: Product = productSchema.parse({
  id: '00a2a2a1-2931-4888-825e-b3ce2a62171f',
  sku: 'YW60 YURAK',
  barcode: null,
  categoryId: 'd727d287-53fa-4f0b-b776-5fbe9c08b016',
  nameRu: 'JELLY LOLLIPOP',
  nameUz: 'Jelly Lollipop, yurak',
  nameUzc: null,
  nameEn: null,
  descriptionRu: null,
  descriptionUz: null,
  packType: 'A',
  piecesPerBox: 270,
  blocksPerBox: 9,
  piecesPerBlock: 30,
  imageUrl: '/api/media/cae00326-8533-4f10-b442-c6b94473b5dc.webp',
  pricing: {
    currency: 'UZS',
    prices: [
      { unit: 'BOX', priceUzs: '486000' },
      { unit: 'BLOCK', priceUzs: '54000' },
    ],
    informationalPiecePriceUzs: '1800',
  },
})

describe('pack', () => {
  it('lists the units a product is sold by', () => {
    expect(sellableUnits(typeA)).toEqual(['BOX', 'BLOCK'])
  })

  it('returns the price of a sold unit and refuses an unsold one', () => {
    expect(priceOf(typeA, 'BLOCK')).toBe('54000')
    expect(() => priceOf(typeA, 'PIECE')).toThrow(RangeError)
  })

  it('falls back to the first unit when the requested one is not sold', () => {
    expect(resolveUnit(typeA, 'BLOCK')).toBe('BLOCK')
    expect(resolveUnit(typeA, 'PIECE')).toBe('BOX')
  })

  it('picks the name for a language and falls back without inventing one', () => {
    expect(localizedName(typeA, 'uz')).toBe('Jelly Lollipop, yurak')
    expect(localizedName(typeA, 'ru')).toBe('JELLY LOLLIPOP')
    expect(localizedName(typeA, 'en')).toBe('Jelly Lollipop, yurak')
  })

  it('rejects a response that breaks the contract', () => {
    expect(
      productSchema.safeParse({ ...typeA, pricing: { ...typeA.pricing, prices: [] } }).success,
    ).toBe(false)
    expect(productSchema.safeParse({ ...typeA, piecesPerBox: 0 }).success).toBe(false)
  })
})
