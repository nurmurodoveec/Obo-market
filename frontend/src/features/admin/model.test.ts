import { describe, expect, it } from 'vitest'
import { normalizeFilter, type AccountFilter } from './model'

const filter = (patch: Partial<AccountFilter>): AccountFilter => ({
  role: null,
  customerType: null,
  sort: 'NEWEST',
  query: '',
  page: 1,
  ...patch,
})

describe('normalizeFilter', () => {
  it('keeps a customer type only for customers', () => {
    expect(normalizeFilter(filter({ role: 'CUSTOMER', customerType: 'DEBT' })).customerType).toBe(
      'DEBT',
    )
    expect(normalizeFilter(filter({ role: 'EMPLOYEE', customerType: 'DEBT' })).customerType).toBe(
      null,
    )
    expect(normalizeFilter(filter({ customerType: 'RETAIL' })).customerType).toBe(null)
  })

  it('sorts by name only within one role, as the API requires', () => {
    expect(normalizeFilter(filter({ role: 'EMPLOYEE', sort: 'NAME' })).sort).toBe('NAME')
    expect(normalizeFilter(filter({ sort: 'NAME' })).sort).toBe('NEWEST')
  })

  it('trims the search text and cuts it to what the API accepts', () => {
    expect(normalizeFilter(filter({ query: '  aziz  ' })).query).toBe('aziz')
    expect(normalizeFilter(filter({ query: 'a'.repeat(140) })).query).toHaveLength(100)
  })

  it('reads anything that is not a page number as the first page', () => {
    for (const page of [0, -3, Number.NaN, 0.4]) {
      expect(normalizeFilter(filter({ page })).page).toBe(1)
    }
    expect(normalizeFilter(filter({ page: 3.9 })).page).toBe(3)
  })
})
