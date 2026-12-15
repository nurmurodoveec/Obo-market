import { describe, expect, it } from 'vitest'
import { LANGUAGES } from '@/shared/i18n/messages'
import { seasonOf, untilNewYear } from './season'
import { SEASON_COPY } from './seasonCopy'

describe('season', () => {
  it('maps months to seasons; December is the New Year season', () => {
    expect(seasonOf(new Date(2026, 11, 15))).toBe('newyear')
    expect(seasonOf(new Date(2027, 0, 20))).toBe('winter')
    expect(seasonOf(new Date(2027, 3, 10))).toBe('spring')
    expect(seasonOf(new Date(2027, 6, 10))).toBe('summer')
    expect(seasonOf(new Date(2027, 9, 10))).toBe('autumn')
  })

  it('counts down to the next 1 January', () => {
    expect(untilNewYear(new Date(2026, 11, 31, 23, 59, 30))).toEqual({
      days: 0,
      hours: 0,
      minutes: 0,
      seconds: 30,
    })
    expect(untilNewYear(new Date(2026, 11, 30, 0, 0, 0)).days).toBe(2)
  })

  it('has every seasonal text in every language', () => {
    for (const copy of Object.values(SEASON_COPY)) {
      for (const text of Object.values(copy)) {
        for (const lang of LANGUAGES) expect(text[lang].trim()).not.toBe('')
      }
    }
  })
})
