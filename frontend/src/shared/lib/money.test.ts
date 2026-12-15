import { describe, expect, it } from 'vitest'
import { formatUzs, multiplyUzs, parseUzs } from './money'

describe('money', () => {
  it("parses whole so'm amounts", () => {
    expect(parseUzs('486000')).toBe(486000n)
    expect(parseUzs('0')).toBe(0n)
  })

  it('rejects anything that is not a plain non-negative integer', () => {
    for (const bad of ['', '-1', '1.5', '01', '1e3', ' 5', '9223372036854775808']) {
      expect(() => parseUzs(bad)).toThrow(RangeError)
    }
  })

  it('groups thousands with spaces', () => {
    expect(formatUzs(486000n)).toBe('486 000')
    expect(formatUzs('2318400')).toBe('2 318 400')
    expect(formatUzs(999n)).toBe('999')
  })

  it('multiplies exactly, without floating point', () => {
    expect(multiplyUzs(54000n, 9)).toBe(486000n)
    expect(() => multiplyUzs(1n, 0)).toThrow(RangeError)
    expect(() => multiplyUzs(9_223_372_036_854_775_807n, 2)).toThrow(RangeError)
  })
})
