/**
 * Uzbekistan phone numbers as the API stores them: `+998` and nine digits. The rules are the
 * API's (`PhoneNumber` in the backend); reading a number here only saves a round trip, the API
 * decides.
 */
const SEPARATORS = /[ ().\-\u00a0]/g
const NATIONAL = /^[0-9]{9}$/
const STORED = /^\+998([0-9]{2})([0-9]{3})([0-9]{2})([0-9]{2})$/

/**
 * A number as people write it, in its stored form: nine national digits, or with 998 or +998 in
 * front, with spaces, dots, dashes and brackets anywhere. Nothing when it is not one: whatever
 * else is written in it is still there when the digits are counted.
 */
export function readPhone(typed: string): string | null {
  const trimmed = typed.trim()
  if (trimmed.length > 64) return null
  let digits = trimmed.replace(SEPARATORS, '')
  if (digits.startsWith('+998')) digits = digits.slice(4)
  else if (digits.length === 12 && digits.startsWith('998')) digits = digits.slice(3)
  return NATIONAL.test(digits) ? `+998${digits}` : null
}

/** A stored number spaced for reading, `+998 90 123 45 67`; anything else as it is. */
export function formatPhone(stored: string): string {
  const parts = STORED.exec(stored)
  return parts ? `+998 ${parts[1]} ${parts[2]} ${parts[3]} ${parts[4]}` : stored
}
