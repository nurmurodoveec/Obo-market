import { describe, expect, it } from 'vitest'
import { ApiError } from '@/shared/api/http'
import { authErrorMessage } from './errors'

describe('authErrorMessage', () => {
  it('has its own text for every failure a customer can fix', () => {
    for (const code of [
      'INVALID_CREDENTIALS',
      'RATE_LIMITED',
      'INVALID_PHONE',
      'INVALID_CUSTOMER_PASSWORD',
      'BLOCKED_CUSTOMER_PASSWORD',
      'ACCOUNT_CONFLICT',
    ]) {
      expect(authErrorMessage(new ApiError(400, code))).toBe(`auth.error.${code}`)
    }
  })

  it('falls back to one general text for anything else', () => {
    expect(authErrorMessage(new ApiError(500, 'INTERNAL_ERROR'))).toBe('auth.error.unknown')
    expect(authErrorMessage(new TypeError('Failed to fetch'))).toBe('auth.error.unknown')
    expect(authErrorMessage(new ApiError(500, 'constructor'))).toBe('auth.error.unknown')
  })
})
