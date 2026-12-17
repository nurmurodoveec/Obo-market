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

const CATALOG_MESSAGE_BY_CODE: Record<string, MessageKey> = {
  VERSION_CONFLICT: 'admin.catalog.error.VERSION_CONFLICT',
  NOT_FOUND: 'admin.catalog.error.NOT_FOUND',
  UZ_NAME_REQUIRED: 'admin.catalog.error.UZ_NAME_REQUIRED',
  CATEGORY_NOT_FOUND: 'admin.catalog.error.CATEGORY_NOT_FOUND',
  CATALOG_CONFLICT: 'admin.catalog.error.CATALOG_CONFLICT',
  CATALOG_REFERENCE_CONFLICT: 'admin.catalog.error.CATALOG_REFERENCE_CONFLICT',
  CATALOG_BUSY: 'admin.catalog.error.CATALOG_BUSY',
  OVERRIDE_INCOMPATIBLE: 'admin.catalog.error.OVERRIDE_INCOMPATIBLE',
  PRODUCT_ARCHIVE_REQUIRED: 'admin.catalog.error.PRODUCT_ARCHIVE_REQUIRED',
  PRODUCT_IN_USE: 'admin.catalog.error.PRODUCT_IN_USE',
  CATEGORY_IN_USE: 'admin.catalog.error.CATEGORY_IN_USE',
  INVALID_REQUEST: 'admin.catalog.error.INVALID_REQUEST',
  REQUEST_TOO_LARGE: 'admin.catalog.error.INVALID_REQUEST',
  INVALID_IMAGE: 'admin.catalog.error.INVALID_IMAGE',
  INVALID_UPLOAD: 'admin.catalog.error.INVALID_IMAGE',
  MEDIA_BUSY: 'admin.catalog.error.MEDIA_BUSY',
  MEDIA_UNAVAILABLE: 'admin.catalog.error.MEDIA_UNAVAILABLE',
  FORBIDDEN: 'admin.error.FORBIDDEN',
}

/** The text for a failed change to products or categories. */
export function catalogErrorMessage(error: unknown): MessageKey {
  const known = error instanceof ApiError ? CATALOG_MESSAGE_BY_CODE[error.code] : undefined
  return known ?? 'auth.error.unknown'
}

/**
 * Whether a refusal means the form was filled in on a record that has changed or gone since: its
 * version is then useless and the form must start again from what is true now.
 */
export function isCatalogOutOfDate(error: unknown): boolean {
  return error instanceof ApiError && ['VERSION_CONFLICT', 'NOT_FOUND'].includes(error.code)
}

const IMPORT_MESSAGE_BY_CODE: Record<string, MessageKey> = {
  INVALID_IMPORT_FILE: 'admin.import.error.INVALID_IMPORT_FILE',
  INVALID_UPLOAD: 'admin.import.error.INVALID_UPLOAD',
  REQUEST_TOO_LARGE: 'admin.import.error.INVALID_UPLOAD',
  IMPORT_BUSY: 'admin.import.error.IMPORT_BUSY',
  IMPORT_EXPIRED: 'admin.import.error.IMPORT_EXPIRED',
  IMPORT_CONFLICT: 'admin.import.error.IMPORT_CONFLICT',
  // A review that is someone else's, from before a new sign-in, or no longer readable.
  NOT_FOUND: 'admin.import.error.IMPORT_GONE',
  INVALID_IMPORT: 'admin.import.error.IMPORT_GONE',
}

/** The text for a file that could not be reviewed, or a review that could not be saved. */
export function importErrorMessage(error: unknown): MessageKey {
  const known = error instanceof ApiError ? IMPORT_MESSAGE_BY_CODE[error.code] : undefined
  return known ?? catalogErrorMessage(error)
}

/**
 * Whether a refusal to save means the review itself is of no more use: it expired, or what it
 * relied on has changed. Asking again with it would be refused again; the file must be reviewed
 * anew. Anything else (the API busy, the network gone) leaves the review as good as it was.
 */
export function isImportReviewSpent(error: unknown): boolean {
  return error instanceof ApiError && [400, 404, 409].includes(error.status)
}
