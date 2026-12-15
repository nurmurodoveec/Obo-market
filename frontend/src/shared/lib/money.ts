/**
 * Money in this system is whole Uzbek so'm. The API sends amounts as decimal strings
 * because they are 64-bit integers; we keep them as bigint and never use floating point.
 */
const UZS_PATTERN = /^[1-9][0-9]{0,18}$|^0$/
export const MAX_UZS = 9_223_372_036_854_775_807n

export function parseUzs(value: string): bigint {
  if (!UZS_PATTERN.test(value)) throw new RangeError(`Not a so'm amount: ${value}`)
  const amount = BigInt(value)
  if (amount > MAX_UZS) throw new RangeError(`So'm amount out of range: ${value}`)
  return amount
}

/** 1234567n -> "1 234 567" (thin grouping with a regular space, as used in Uzbekistan). */
export function formatUzs(amount: bigint | string): string {
  const value = typeof amount === 'bigint' ? amount : parseUzs(amount)
  return value.toString().replace(/\B(?=(\d{3})+(?!\d))/g, ' ')
}

export function multiplyUzs(unitPrice: bigint, quantity: number): bigint {
  if (!Number.isSafeInteger(quantity) || quantity < 1)
    throw new RangeError('Quantity must be a positive integer')
  const total = unitPrice * BigInt(quantity)
  if (total > MAX_UZS) throw new RangeError('Total is out of range')
  return total
}
