import { describe, expect, it } from 'vitest'
import { formatDateTime, formatTime } from './date'

describe('formatDateTime', () => {
  it('shows Tashkent time with digits only', () => {
    expect(formatDateTime('2026-12-15T13:55:08.629Z')).toBe('15.12.2026, 18:55')
  })

  it('moves to the next day when Tashkent is already past midnight', () => {
    expect(formatDateTime('2026-12-31T19:30:00.000Z')).toBe('01.01.2027, 00:30')
  })
})

describe('formatTime', () => {
  it('shows the time of day in Tashkent, on a 24-hour clock', () => {
    expect(formatTime('2026-12-17T12:08:04.468Z')).toBe('17:08')
    expect(formatTime('2026-12-31T19:00:00.000Z')).toBe('00:00')
  })
})
