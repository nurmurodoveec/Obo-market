import { describe, expect, it } from 'vitest'
import { formatPhone, readPhone } from './phone'

describe('readPhone', () => {
  it('reads every usual way of writing one number as the same stored number', () => {
    for (const typed of [
      '901234567',
      '90 123 45 67',
      '(90) 123-45-67',
      '90.123.45.67',
      '998901234567',
      '+998901234567',
      '+998 (90) 123 45 67',
      '  +998\u00a090\u00a0123\u00a045\u00a067  ',
    ]) {
      expect(readPhone(typed), typed).toBe('+998901234567')
    }
  })

  it('reads nothing from what is no Uzbekistan phone number', () => {
    for (const typed of [
      '',
      '   ',
      '12345',
      '90123456',
      '9012345678',
      '+7 900 123 45 67',
      '+99890123456',
      '+9989012345678',
      '998 90 123 45 6',
      '99890123456',
      '++998901234567',
      '+998901234567x',
      'telefon',
      '90\t1234567',
      '٩٠١٢٣٤٥٦٧',
    ]) {
      expect(readPhone(typed), typed).toBeNull()
    }
  })

  it('takes twelve digits for a number only when they begin with 998', () => {
    expect(readPhone('998123456789')).toBe('+998123456789')
    expect(readPhone('997123456789')).toBeNull()
    // Nine digits that happen to begin with 998 are a national number.
    expect(readPhone('998123456')).toBe('+998998123456')
  })

  it('reads at most sixty-four characters, without the space around them', () => {
    const spaced = `90${' '.repeat(55)}1234567`
    expect(spaced).toHaveLength(64)
    expect(readPhone(` ${spaced} `)).toBe('+998901234567')
    expect(readPhone(`90${' '.repeat(56)}1234567`)).toBeNull()
  })
})

describe('formatPhone', () => {
  it('spaces a stored number for reading', () => {
    expect(formatPhone('+998901234567')).toBe('+998 90 123 45 67')
    expect(readPhone(formatPhone('+998935550011'))).toBe('+998935550011')
  })

  it('leaves alone what is not a stored number', () => {
    expect(formatPhone('901234567')).toBe('901234567')
    expect(formatPhone('')).toBe('')
  })
})
