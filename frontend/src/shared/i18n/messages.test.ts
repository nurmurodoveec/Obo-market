import { describe, expect, it } from 'vitest'
import { translate } from './I18nProvider'
import { LANGUAGES, MESSAGES } from './messages'

describe('messages', () => {
  it('every language has every key, with a non-empty text', () => {
    const keys = Object.keys(MESSAGES.uz).sort()
    for (const lang of LANGUAGES) {
      expect(Object.keys(MESSAGES[lang]).sort()).toEqual(keys)
      for (const text of Object.values(MESSAGES[lang])) expect(text.trim()).not.toBe('')
    }
  })

  it('every language keeps the same placeholders as the source text', () => {
    const placeholders = (text: string) => (text.match(/\{\w+\}/g) ?? []).sort()
    for (const lang of LANGUAGES) {
      for (const key of Object.keys(MESSAGES.uz) as (keyof typeof MESSAGES.uz)[]) {
        expect(placeholders(MESSAGES[lang][key]), `${lang}:${key}`).toEqual(
          placeholders(MESSAGES.uz[key]),
        )
      }
    }
  })

  it('fills in parameters', () => {
    expect(translate('uz', 'pack.A', { blocks: 9, pieces: 30 })).toBe('Qutida 9 blok × 30 dona')
  })
})
