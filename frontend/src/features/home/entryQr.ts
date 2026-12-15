/**
 * The QR code for https://obo.markets (version 2, error correction M), one string per row,
 * `1` for a dark module. It is fixed data rather than something computed in the browser, so the
 * page needs no QR library; `entryQr.test.ts` keeps it from being altered by accident.
 */
export const ENTRY_QR = [
  '1111111010001101101111111',
  '1000001000101100101000001',
  '1011101000101001001011101',
  '1011101011111111101011101',
  '1011101011110101101011101',
  '1000001011101010101000001',
  '1111111010101010101111111',
  '0000000010101010100000000',
  '1000101111001111011111001',
  '1111100110010011100011010',
  '1000101110100111110111100',
  '1111010000110100111110110',
  '1101011001001100111101111',
  '1111000001100111100010010',
  '0011111010100001001111100',
  '0011010101001011101110110',
  '1100011110010110111111100',
  '0000000011001000100010000',
  '1111111010011110101010000',
  '1000001001010100100011101',
  '1011101011101100111111101',
  '1011101000100111001100111',
  '1011101001000000011001010',
  '1000001000101011001111110',
  '1111111011110111000000111',
] as const

/** Blank modules a scanner needs around the code. */
export const QUIET_ZONE = 4

/** The dark modules as one SVG path, offset by the quiet zone. */
export function entryQrPath(): string {
  return ENTRY_QR.flatMap((row, y) =>
    [...row].map((module, x) =>
      module === '1' ? `M${x + QUIET_ZONE} ${y + QUIET_ZONE}h1v1h-1z` : '',
    ),
  ).join('')
}
