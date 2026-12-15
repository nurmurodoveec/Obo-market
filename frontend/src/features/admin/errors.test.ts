import { describe, expect, it } from 'vitest'
import { ApiError } from '@/shared/api/http'
import { adminErrorMessage, staffPasswordErrorMessage, staffSignInErrorMessage } from './errors'

describe('the texts for failures in the staff workspace', () => {
  it('names what went wrong with a change to an account', () => {
    expect(adminErrorMessage(new ApiError(409, 'ACCOUNT_CONFLICT'))).toBe(
      'admin.error.ACCOUNT_CONFLICT',
    )
    expect(adminErrorMessage(new ApiError(409, 'ACCOUNT_STALE'))).toBe('admin.error.ACCOUNT_STALE')
    expect(adminErrorMessage(new ApiError(404, 'ACCOUNT_NOT_FOUND'))).toBe(
      'admin.error.ACCOUNT_NOT_FOUND',
    )
    expect(adminErrorMessage(new ApiError(429, 'RATE_LIMITED'))).toBe('auth.error.RATE_LIMITED')
    expect(adminErrorMessage(new ApiError(500, 'INTERNAL_ERROR'))).toBe('auth.error.unknown')
    expect(adminErrorMessage(new TypeError('offline'))).toBe('auth.error.unknown')
  })

  it('speaks of a login, not a phone number, at staff sign-in', () => {
    expect(staffSignInErrorMessage(new ApiError(401, 'INVALID_CREDENTIALS'))).toBe(
      'admin.login.error.INVALID_CREDENTIALS',
    )
    expect(staffSignInErrorMessage(new ApiError(429, 'RATE_LIMITED'))).toBe(
      'auth.error.RATE_LIMITED',
    )
    expect(staffSignInErrorMessage(new ApiError(400, 'INVALID_REQUEST'))).toBe('auth.error.unknown')
  })

  it('tells a wrong current password from a new one that is too short', () => {
    expect(staffPasswordErrorMessage(new ApiError(401, 'INVALID_CREDENTIALS'))).toBe(
      'account.error.currentPassword',
    )
    expect(staffPasswordErrorMessage(new ApiError(400, 'INVALID_PASSWORD'))).toBe(
      'admin.password.error.INVALID_PASSWORD',
    )
    expect(staffPasswordErrorMessage(new Error('?'))).toBe('auth.error.unknown')
  })
})
