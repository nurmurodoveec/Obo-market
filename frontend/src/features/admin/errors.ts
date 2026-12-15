import { ApiError } from '@/shared/api/http'
import type { MessageKey } from '@/shared/i18n/messages'

const MESSAGE_BY_CODE: Record<string, MessageKey> = {
  ACCOUNT_CONFLICT: 'admin.error.ACCOUNT_CONFLICT',
  INVALID_REQUEST: 'admin.error.INVALID_REQUEST',
  ACCOUNT_STALE: 'admin.error.ACCOUNT_STALE',
  ACCOUNT_NOT_FOUND: 'admin.error.ACCOUNT_NOT_FOUND',
  FORBIDDEN: 'admin.error.FORBIDDEN',
  RATE_LIMITED: 'auth.error.RATE_LIMITED',
}

/** The text to show for a failed change in the staff workspace. */
export function adminErrorMessage(error: unknown): MessageKey {
  const known = error instanceof ApiError ? MESSAGE_BY_CODE[error.code] : undefined
  return known ?? 'auth.error.unknown'
}

/** The text for a failed staff sign-in: there the name is a login, not a phone number. */
export function staffSignInErrorMessage(error: unknown): MessageKey {
  if (error instanceof ApiError && error.code === 'INVALID_CREDENTIALS') {
    return 'admin.login.error.INVALID_CREDENTIALS'
  }
  if (error instanceof ApiError && error.code === 'RATE_LIMITED') return 'auth.error.RATE_LIMITED'
  return 'auth.error.unknown'
}

/** The text for a failed staff password change. */
export function staffPasswordErrorMessage(error: unknown): MessageKey {
  if (error instanceof ApiError) {
    if (error.code === 'INVALID_CREDENTIALS') return 'account.error.currentPassword'
    if (error.code === 'INVALID_PASSWORD') return 'admin.password.error.INVALID_PASSWORD'
    if (error.code === 'RATE_LIMITED') return 'auth.error.RATE_LIMITED'
  }
  return 'auth.error.unknown'
}

const STAFF_MESSAGE_BY_CODE: Record<string, MessageKey> = {
  RBAC_STALE: 'admin.staff.error.RBAC_STALE',
  ACCOUNT_CONFLICT: 'admin.staff.error.ACCOUNT_CONFLICT',
  ROLE_UNAVAILABLE: 'admin.staff.error.ROLE_UNAVAILABLE',
  NOT_FOUND: 'admin.staff.error.NOT_FOUND',
  RBAC_VERSION_LIMIT: 'admin.staff.error.RBAC_VERSION_LIMIT',
  INVALID_REQUEST: 'admin.staff.error.INVALID_REQUEST',
  FORBIDDEN: 'admin.error.FORBIDDEN',
  RATE_LIMITED: 'auth.error.RATE_LIMITED',
}

/** The text for a failed change to roles or employees. */
export function staffErrorMessage(error: unknown): MessageKey {
  const known = error instanceof ApiError ? STAFF_MESSAGE_BY_CODE[error.code] : undefined
  return known ?? 'auth.error.unknown'
}

/**
 * Whether a refusal means the form was filled in on something that has changed since: its
 * version is then useless and the form must be opened again on what is true now.
 */
export function isOutOfDate(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    ['RBAC_STALE', 'NOT_FOUND', 'ROLE_UNAVAILABLE'].includes(error.code)
  )
}
