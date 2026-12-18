import { describe, expect, it } from 'vitest'
import { formatUzs } from '@/shared/lib/money'
import { leastPrice, personalPriceListSchema, readPrice } from './model'

const blocks = { packType: 'A', piecesPerBox: 720, piecesPerBlock: 60 } as const
const box = { packType: 'B', piecesPerBox: 60, piecesPerBlock: null } as const
const price = {
  id: '9e000000-0000-4000-8000-000000000001',
  customerId: '3d8c88ec-d781-46d5-9f2b-bf171ea1a14e',
  productId: '7a000000-0000-4000-8000-000000000001',
  unit: 'BOX',
  priceUzs: '14000',
  version: 1,
}

describe('leastPrice', () => {
  it('is half a so‘m a piece, rounded up, for the package that holds the pieces', () => {
    expect(leastPrice(blocks, 'BLOCK')).toBe(30n)
    expect(leastPrice(box, 'BOX')).toBe(30n)
    expect(leastPrice({ ...box, piecesPerBox: 25 }, 'BOX')).toBe(13n)
    expect(leastPrice({ ...box, piecesPerBox: 1 }, 'BOX')).toBe(1n)
    expect(leastPrice({ ...blocks, piecesPerBlock: 2 }, 'BLOCK')).toBe(1n)
  })

  it('is nothing for a package no piece price is worked out from', () => {
    expect(leastPrice(blocks, 'BOX')).toBeNull()
    expect(leastPrice(blocks, 'PIECE')).toBeNull()
    expect(leastPrice(box, 'PIECE')).toBeNull()
    expect(leastPrice(box, 'BLOCK')).toBeNull()
  })
})

describe('readPrice', () => {
  it('reads whole so‘m, with or without spaces between the thousands', () => {
    expect(readPrice('14500', blocks, 'BLOCK')).toEqual({ amount: 14500n })
    expect(readPrice(formatUzs('1250000'), blocks, 'BOX')).toEqual({ amount: 1250000n })
    expect(readPrice(' 14 500 ', box, 'BOX')).toEqual({ amount: 14500n })
  })

  it('refuses what is not an amount', () => {
    for (const typed of ['', '0', '-5', '12.5', '12,5', 'o‘n ming', '1e5', '0100']) {
      expect(readPrice(typed, box, 'BOX')).toEqual({ problem: 'admin.prices.problem.amount' })
    }
  })

  it('refuses a price that would leave a piece costing nothing, and says the least', () => {
    expect(readPrice('29', box, 'BOX')).toEqual({
      problem: 'admin.prices.problem.tooLow',
      least: 30n,
    })
    expect(readPrice('30', box, 'BOX')).toEqual({ amount: 30n })
    expect(readPrice('29', blocks, 'BLOCK')).toEqual({
      problem: 'admin.prices.problem.tooLow',
      least: 30n,
    })
    // The box of a type-A product holds blocks: any price will do.
    expect(readPrice('1', blocks, 'BOX')).toEqual({ amount: 1n })
  })
})

describe('personalPriceListSchema', () => {
  it('accepts the list as the API gives it', () => {
    expect(personalPriceListSchema.parse({ items: [price] }).items).toEqual([price])
  })

  it('rejects a price that is not whole so‘m, a package that does not exist, a version of none', () => {
    for (const patch of [
      { priceUzs: '0' },
      { priceUzs: '14000.50' },
      { priceUzs: 14000 },
      { unit: 'PALLET' },
      { version: 0 },
      { productId: 'bar' },
    ]) {
      expect(personalPriceListSchema.safeParse({ items: [{ ...price, ...patch }] }).success).toBe(
        false,
      )
    }
  })
})
