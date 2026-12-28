import { describe, expect, it } from 'vitest'
import { ApiError } from '@/shared/api/http'
import {
  adminErrorMessage,
  isAboutThePhone,
  priceErrorMessage,
  profileErrorMessage,
  staffPasswordErrorMessage,
  staffSignInErrorMessage,
} from './errors'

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
    // A code is looked up among the table's own entries only.
    expect(adminErrorMessage(new ApiError(500, 'toString'))).toBe('auth.error.unknown')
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

  it('names what went wrong with a price agreed with one customer', () => {
    const said = (status: number, code: string) => priceErrorMessage(new ApiError(status, code))
    expect(said(400, 'UNSUPPORTED_UNIT')).toBe('admin.prices.error.UNSUPPORTED_UNIT')
    expect(said(400, 'INVALID_MONEY')).toBe('admin.prices.error.INVALID_MONEY')
    expect(said(409, 'VERSION_CONFLICT')).toBe('admin.prices.error.VERSION_CONFLICT')
    expect(said(404, 'NOT_FOUND')).toBe('admin.prices.error.NOT_FOUND')
    // Whatever else the catalog refuses with is said the way the catalog says it.
    expect(said(409, 'CATALOG_BUSY')).toBe('admin.catalog.error.CATALOG_BUSY')
    expect(said(500, 'toString')).toBe('auth.error.unknown')
    expect(priceErrorMessage(new TypeError('offline'))).toBe('auth.error.unknown')
  })

  it('names what went wrong with a change to a customer’s profile', () => {
    const said = (status: number, code: string) => profileErrorMessage(new ApiError(status, code))
    expect(said(400, 'INVALID_PHONE')).toBe('admin.customer.problem.phone')
    expect(said(409, 'ACCOUNT_CONFLICT')).toBe('admin.customer.error.ACCOUNT_CONFLICT')
    expect(said(409, 'CUSTOMER_PROFILE_STALE')).toBe('admin.customer.error.STALE')
    expect(said(409, 'CUSTOMER_PROFILE_UNCHANGED')).toBe('admin.customer.error.UNCHANGED')
    expect(said(409, 'CUSTOMER_PROFILE_LIMIT')).toBe('admin.customer.error.LIMIT')
    expect(said(409, 'CUSTOMER_CREDENTIAL_LIMIT')).toBe('admin.customer.error.LIMIT')
    expect(said(404, 'NOT_FOUND')).toBe('admin.customer.none')
    // Whatever else is said the way the accounts say it.
    expect(said(403, 'FORBIDDEN')).toBe('admin.error.FORBIDDEN')
    expect(said(400, 'INVALID_REQUEST')).toBe('admin.error.INVALID_REQUEST')
    expect(said(500, 'toString')).toBe('auth.error.unknown')
    expect(profileErrorMessage(new TypeError('offline'))).toBe('auth.error.unknown')
  })

  it('tells a refusal about the phone number from every other', () => {
    expect(isAboutThePhone(new ApiError(400, 'INVALID_PHONE'))).toBe(true)
    expect(isAboutThePhone(new ApiError(409, 'ACCOUNT_CONFLICT'))).toBe(true)
    expect(isAboutThePhone(new ApiError(409, 'CUSTOMER_PROFILE_STALE'))).toBe(false)
    expect(isAboutThePhone(new ApiError(400, 'INVALID_REQUEST'))).toBe(false)
    expect(isAboutThePhone(new TypeError('offline'))).toBe(false)
  })
})
