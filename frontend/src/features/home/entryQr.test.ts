import { createHash } from 'node:crypto'
import { describe, expect, it } from 'vitest'
import { ENTRY_QR, entryQrPath } from './entryQr'

describe('the QR code that opens the shop', () => {
  it('is the 25 by 25 code that was checked with a QR reader to open https://obo.markets', () => {
    expect(ENTRY_QR).toHaveLength(25)
    expect(ENTRY_QR.every((row) => /^[01]{25}$/.test(row))).toBe(true)
    expect(createHash('sha256').update(ENTRY_QR.join('\n')).digest('hex')).toBe(
      '4e323cb96b7708383566d86723717e572a9c46dd395d2650c56e871a6db09fa0',
    )
  })

  it('has the three finder squares a scanner looks for', () => {
    const finder = ['1111111', '1000001', '1011101', '1011101', '1011101', '1000001', '1111111']
    const square = (top: number, left: number) =>
      ENTRY_QR.slice(top, top + 7).map((row) => row.slice(left, left + 7))
    expect(square(0, 0)).toEqual(finder)
    expect(square(0, 18)).toEqual(finder)
    expect(square(18, 0)).toEqual(finder)
  })

  it('draws one square per dark module, inside the quiet zone', () => {
    const dark = ENTRY_QR.join('').split('1').length - 1
    const path = entryQrPath()
    expect(path.split('M').length - 1).toBe(dark)
    expect(path.startsWith('M4 4h1v1h-1z')).toBe(true)
  })
})
