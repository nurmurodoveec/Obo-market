import { beforeEach, describe, expect, it } from 'vitest'
import { readAttempt, readPlacedOrder, writeAttempt, writePlacedOrder } from './storage'

const attempt = {
  quoteToken: 'q'.repeat(43),
  requestKey: '0f0e0d0c-0b0a-4908-8706-050403020100',
}
const order = {
  id: '5b000000-0000-4000-8000-0000000000aa',
  number: 'OBO-5B0000000000400080000000000000AA',
  currency: 'UZS' as const,
  totalUzs: '380000',
  deliveryMethod: 'STORE' as const,
  status: 'NEW' as const,
  createdAt: '2026-12-15T13:55:08.629Z',
  publicToken: 'p'.repeat(43),
}

beforeEach(() => sessionStorage.clear())

describe('the attempt whose result is unknown', () => {
  it('is kept for the buyer who made it and for nobody else', () => {
    writeAttempt('guest', attempt)

    expect(readAttempt('guest')).toEqual(attempt)
    expect(readAttempt('5c000000-0000-4000-8000-000000000001')).toBeNull()
  })

  it('keeps the promise that the order is not created without the payment step', () => {
    writeAttempt('guest', { ...attempt, requirePaymentQr: true })

    expect(readAttempt('guest')).toEqual({ ...attempt, requirePaymentQr: true })
  })

  it('is forgotten once its result is known', () => {
    writeAttempt('guest', attempt)
    writeAttempt('guest', null)

    expect(readAttempt('guest')).toBeNull()
  })

  it('is ignored when what is stored is not an attempt', () => {
    sessionStorage.setItem('obo:checkout-attempt:v1', '{"buyer":"guest","quoteToken":"x"}')
    expect(readAttempt('guest')).toBeNull()
    sessionStorage.setItem('obo:checkout-attempt:v1', 'not json')
    expect(readAttempt('guest')).toBeNull()
  })

  it('never holds the buyer’s contact details', () => {
    writeAttempt('guest', attempt)

    expect(Object.keys(JSON.parse(sessionStorage.getItem('obo:checkout-attempt:v1')!))).toEqual([
      'buyer',
      'quoteToken',
      'requestKey',
    ])
  })
})

describe('the order just placed', () => {
  it('is kept for the confirmation page', () => {
    expect(readPlacedOrder()).toBeNull()

    writePlacedOrder(order)

    expect(readPlacedOrder()).toEqual(order)
  })
})
