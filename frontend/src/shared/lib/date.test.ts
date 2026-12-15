import { describe, expect, it } from 'vitest'
import { formatDateTime } from './date'

describe('formatDateTime', () => {
  it('shows Tashkent time with digits only', () => {
    expect(formatDateTime('2026-12-15T13:55:08.629Z')).toBe('15.12.2026, 18:55')
  })

  it('moves to the next day when Tashkent is already past midnight', () => {
    expect(formatDateTime('2026-12-31T19:30:00.000Z')).toBe('01.01.2027, 00:30')
  })
})
