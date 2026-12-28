import { describe, expect, it } from 'vitest'
import {
  isClosed,
  isGathered,
  isPrintable,
  nextStatus,
  normalizeFilter,
  staffOrderPageSchema,
  staffOrderSchema,
} from './model'
import { line, order, summary } from './testing'

const at = (status: string, deliveryMethod = 'STORE', inventoryWorkflow = 'LEGACY') =>
  nextStatus({ status, deliveryMethod, inventoryWorkflow } as Parameters<typeof nextStatus>[0])

describe('the next status of an order', () => {
  it.each([
    ['NEW', 'CONFIRMED'],
    ['CONFIRMED', 'PREPARING'],
    ['PREPARING', 'READY'],
    ['READY', 'COMPLETED'],
    ['DELIVERING', 'COMPLETED'],
  ])('after %s comes %s', (status, next) => {
    expect(at(status)).toBe(next)
  })

  it('goes through the driver only when a driver delivers it', () => {
    expect(at('READY', 'DRIVER')).toBe('DELIVERING')
    for (const method of ['STORE', 'PARKING', 'TROLLEY'])
      expect(at('READY', method)).toBe('COMPLETED')
  })

  it.each(['COMPLETED', 'CANCELLED', 'ISSUED', 'PICKING'])('has none after %s', (status) => {
    expect(at(status)).toBeNull()
  })

  it('has none for an order kept with stock records', () => {
    expect(at('NEW', 'STORE', 'V5')).toBeNull()
  })
})

describe('what an order allows', () => {
  it.each([
    ['NEW', false, false],
    ['CONFIRMED', false, true],
    ['PREPARING', false, true],
    ['READY', false, true],
    ['DELIVERING', false, true],
    ['COMPLETED', true, true],
    ['ISSUED', true, true],
    ['CANCELLED', true, false],
  ] as const)('%s: closed %s, printable %s', (status, closed, printable) => {
    expect(isClosed({ status })).toBe(closed)
    expect(isPrintable({ status })).toBe(printable)
  })

  it('is gathered only when every line is whole and says where from', () => {
    const whole = line({ fulfilledQuantity: 2, fulfillmentSource: 'STORE' })
    const gathered = (items: unknown[]) => isGathered(staffOrderSchema.parse(order({ items })))
    expect(gathered([whole])).toBe(true)
    expect(gathered([whole, line({ position: 2 })])).toBe(false)
    expect(gathered([line({ fulfilledQuantity: 1, fulfillmentSource: 'STORE' })])).toBe(false)
    expect(gathered([line({ fulfilledQuantity: 2, fulfillmentSource: null })])).toBe(false)
  })
})

describe('what the API sends', () => {
  it('reads a page with and without what was paid', () => {
    const pagination = { page: 1, limit: 24, total: 2, totalPages: 1 }
    const items = [summary(), summary({ paidUzs: '0', remainingUzs: '300000', customer: null })]
    expect(staffOrderPageSchema.parse({ items, pagination }).items[1]?.remainingUzs).toBe('300000')
  })

  it('refuses an order without lines, or with a status it does not know', () => {
    expect(staffOrderSchema.safeParse(order()).success).toBe(true)
    expect(staffOrderSchema.safeParse(order({ items: [] })).success).toBe(false)
    expect(staffOrderSchema.safeParse(order({ status: 'LOST' })).success).toBe(false)
  })
})

describe('normalizeFilter', () => {
  it('trims the search to what the API takes and keeps the page a positive whole number', () => {
    const filter = { status: null, sort: 'created_desc', page: 1 } as const
    expect(normalizeFilter({ ...filter, query: `  ${'a'.repeat(200)}  ` }).query).toHaveLength(160)
    expect(normalizeFilter({ ...filter, query: ' Aziz ' }).query).toBe('Aziz')
    for (const page of [0, -3, Number.NaN]) {
      expect(normalizeFilter({ ...filter, query: '', page }).page).toBe(1)
    }
    expect(normalizeFilter({ ...filter, query: '', page: 2.9 }).page).toBe(2)
  })
})
