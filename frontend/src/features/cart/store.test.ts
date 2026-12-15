import { beforeEach, describe, expect, it } from 'vitest'
import { cart, MAX_LINES, MAX_QUANTITY } from './store'

const PRODUCT = '5b000000-0000-4000-8000-000000000001'
const OTHER = '5b000000-0000-4000-8000-000000000002'
const stored = () => JSON.parse(window.localStorage.getItem('obo:cart:v1') ?? '[]') as unknown

describe('cart store', () => {
  beforeEach(() => {
    window.localStorage.clear()
    cart.clear()
  })

  it('adds up repeated additions of the same product and unit', () => {
    cart.add(PRODUCT, 'BOX')
    cart.add(PRODUCT, 'BOX', 2)
    cart.add(PRODUCT, 'BLOCK')

    expect(stored()).toEqual([
      { productId: PRODUCT, unit: 'BOX', quantity: 3 },
      { productId: PRODUCT, unit: 'BLOCK', quantity: 1 },
    ])
  })

  it('keeps quantities between one and the maximum', () => {
    cart.add(PRODUCT, 'BOX')
    cart.setQuantity(PRODUCT, 'BOX', 0)
    expect(stored()).toEqual([{ productId: PRODUCT, unit: 'BOX', quantity: 1 }])

    cart.setQuantity(PRODUCT, 'BOX', MAX_QUANTITY + 50)
    expect(stored()).toEqual([{ productId: PRODUCT, unit: 'BOX', quantity: MAX_QUANTITY }])
  })

  it('removes one line and leaves the others', () => {
    cart.add(PRODUCT, 'BOX')
    cart.add(OTHER, 'PIECE', 4)
    cart.remove(PRODUCT, 'BOX')

    expect(stored()).toEqual([{ productId: OTHER, unit: 'PIECE', quantity: 4 }])
  })

  it('takes no new lines once it is full', () => {
    for (let index = 0; index < MAX_LINES + 5; index++) {
      cart.add(`5b000000-0000-4000-8000-${String(index).padStart(12, '0')}`, 'BOX')
    }

    expect(stored()).toHaveLength(MAX_LINES)
  })

  it('starts empty when what is stored is not a cart', () => {
    window.localStorage.setItem('obo:cart:v1', '{"items":"<script>"}')
    cart.add(PRODUCT, 'BOX')
    expect(stored()).toEqual([{ productId: PRODUCT, unit: 'BOX', quantity: 1 }])

    window.localStorage.setItem('obo:cart:v1', '[{"productId":"x","unit":"BOX","quantity":-4}]')
    cart.add(OTHER, 'BOX')
    expect(stored()).toEqual([{ productId: OTHER, unit: 'BOX', quantity: 1 }])
  })
})
