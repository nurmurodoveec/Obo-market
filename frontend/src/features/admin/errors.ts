import { ApiError } from '@/shared/api/http'
import type { MessageKey } from '@/shared/i18n/messages'
import { own } from '@/shared/lib/own'

type Messages = Readonly<Record<string, MessageKey>>

/** The text a table has for a refusal, if it has one. */
const known = (table: Messages, error: unknown): MessageKey | undefined =>
  error instanceof ApiError ? own(table, error.code) : undefined

const MESSAGE_BY_CODE: Messages = {
  ACCOUNT_CONFLICT: 'admin.error.ACCOUNT_CONFLICT',
  INVALID_REQUEST: 'admin.error.INVALID_REQUEST',
  ACCOUNT_STALE: 'admin.error.ACCOUNT_STALE',
  ACCOUNT_NOT_FOUND: 'admin.error.ACCOUNT_NOT_FOUND',
  FORBIDDEN: 'admin.error.FORBIDDEN',
  RATE_LIMITED: 'auth.error.RATE_LIMITED',
}

/** The text to show for a failed change in the staff workspace. */
export function adminErrorMessage(error: unknown): MessageKey {
  return known(MESSAGE_BY_CODE, error) ?? 'auth.error.unknown'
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

const STAFF_MESSAGE_BY_CODE: Messages = {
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
  return known(STAFF_MESSAGE_BY_CODE, error) ?? 'auth.error.unknown'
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

const CATALOG_MESSAGE_BY_CODE: Messages = {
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
  return known(CATALOG_MESSAGE_BY_CODE, error) ?? 'auth.error.unknown'
}

/**
 * Whether a refusal means the form was filled in on a record that has changed or gone since: its
 * version is then useless and the form must start again from what is true now.
 */
export function isCatalogOutOfDate(error: unknown): boolean {
  return error instanceof ApiError && ['VERSION_CONFLICT', 'NOT_FOUND'].includes(error.code)
}

const PRICE_MESSAGE_BY_CODE: Messages = {
  UNSUPPORTED_UNIT: 'admin.prices.error.UNSUPPORTED_UNIT',
  INVALID_MONEY: 'admin.prices.error.INVALID_MONEY',
  VERSION_CONFLICT: 'admin.prices.error.VERSION_CONFLICT',
  // The customer, the product or the price itself: whichever it was, the list is read again.
  NOT_FOUND: 'admin.prices.error.NOT_FOUND',
}

/** The text for a refused change to a price agreed with one customer. */
export function priceErrorMessage(error: unknown): MessageKey {
  return known(PRICE_MESSAGE_BY_CODE, error) ?? catalogErrorMessage(error)
}

const PROFILE_MESSAGE_BY_CODE: Messages = {
  INVALID_PHONE: 'admin.customer.problem.phone',
  ACCOUNT_CONFLICT: 'admin.customer.error.ACCOUNT_CONFLICT',
  // The profile changed, or the API could not fit the change in: either way it is read again.
  CUSTOMER_PROFILE_STALE: 'admin.customer.error.STALE',
  CUSTOMER_PROFILE_UNCHANGED: 'admin.customer.error.UNCHANGED',
  CUSTOMER_PROFILE_LIMIT: 'admin.customer.error.LIMIT',
  CUSTOMER_CREDENTIAL_LIMIT: 'admin.customer.error.LIMIT',
  NOT_FOUND: 'admin.customer.none',
}

/** The text for a refused change to a customer's profile. */
export function profileErrorMessage(error: unknown): MessageKey {
  return known(PROFILE_MESSAGE_BY_CODE, error) ?? adminErrorMessage(error)
}

/** Whether a refusal is about the phone number that was typed, and belongs beside it. */
export function isAboutThePhone(error: unknown): boolean {
  return error instanceof ApiError && ['INVALID_PHONE', 'ACCOUNT_CONFLICT'].includes(error.code)
}

const IMPORT_MESSAGE_BY_CODE: Messages = {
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
  return known(IMPORT_MESSAGE_BY_CODE, error) ?? catalogErrorMessage(error)
}

/**
 * Whether a refusal to save means the review itself is of no more use: it expired, or what it
 * relied on has changed. Asking again with it would be refused again; the file must be reviewed
 * anew. Anything else (the API busy, the network gone) leaves the review as good as it was.
 */
export function isImportReviewSpent(error: unknown): boolean {
  return error instanceof ApiError && [400, 404, 409].includes(error.status)
}

const ORDER_MESSAGE_BY_CODE: Messages = {
  ORDER_STALE: 'admin.orders.error.ORDER_STALE',
  ORDER_TERMINAL: 'admin.orders.error.ORDER_TERMINAL',
  ORDER_LIMIT: 'admin.orders.error.ORDER_LIMIT',
  INVALID_TRANSITION: 'admin.orders.error.ORDER_STALE',
  ORDER_NOT_PREPARED: 'admin.orders.error.ORDER_NOT_PREPARED',
  // The order has other lines now: this screen was out of date, and has been read again.
  ORDER_ITEMS_CHANGED: 'admin.orders.error.ORDER_STALE',
  ORDER_UNCHANGED: 'admin.orders.correct.unchanged',
  EMPTY_ORDER: 'admin.orders.correct.empty',
  MONEY_OVERFLOW: 'admin.orders.error.MONEY_OVERFLOW',
  ORDER_NOT_CONFIRMED: 'admin.orders.error.ORDER_NOT_CONFIRMED',
  STOCK_ACTIVATION_REQUIRED: 'admin.orders.error.STOCK_ACTIVATION_REQUIRED',
  ORDER_BUSY: 'admin.orders.error.ORDER_BUSY',
  NOT_FOUND: 'admin.orders.error.NOT_FOUND',
  INVALID_REQUEST: 'admin.orders.error.INVALID_REQUEST',
  FORBIDDEN: 'admin.orders.error.FORBIDDEN',
}

const FINANCE_MESSAGE_BY_CODE: Messages = {
  // The order is not what this screen showed any more; it has been read again.
  ORDER_STALE: 'admin.finance.error.ORDER_STALE',
  ORDER_SETTLED: 'admin.finance.error.ORDER_SETTLED',
  ORDER_NOT_COMPLETED: 'admin.finance.error.ORDER_NOT_COMPLETED',
  FINANCE_LEGACY_REVIEW: 'admin.finance.legacyReview',
  INVALID_SETTLEMENT: 'admin.finance.settle.problem.amount',
  GUEST_DEBT_FORBIDDEN: 'admin.finance.settle.guest',
  INVALID_PAYMENT_TIME: 'admin.finance.settle.problem.future',
  MONEY_OVERFLOW: 'admin.finance.error.MONEY_OVERFLOW',
  ORDER_LIMIT: 'admin.orders.error.ORDER_LIMIT',
  FINANCE_LIMIT: 'admin.finance.error.REVIEW',
  FINANCE_INTEGRITY: 'admin.finance.error.REVIEW',
  FINANCE_BUSY: 'admin.finance.error.FINANCE_BUSY',
  // The account, or the payment, is not what this screen showed any more; it has been read again.
  FINANCE_STALE: 'admin.finance.error.FINANCE_STALE',
  OVERPAYMENT: 'admin.finance.error.OVERPAYMENT',
  OPENING_EXISTS: 'admin.finance.error.OPENING_EXISTS',
  PAYMENT_ORDER_INVALID: 'admin.finance.error.PAYMENT_ORDER_INVALID',
  PAYMENT_UNCHANGED: 'admin.finance.error.PAYMENT_UNCHANGED',
  GUEST_PAYMENT_CORRECTION_UNSUPPORTED: 'admin.finance.error.GUEST_PAYMENT_CORRECTION_UNSUPPORTED',
  // The same operation with other instructions: only a fault of this screen could send it.
  IDEMPOTENCY_CONFLICT: 'admin.finance.error.FINANCE_BUSY',
  NOT_FOUND: 'admin.finance.error.NOT_FOUND',
  INVALID_REQUEST: 'admin.orders.error.INVALID_REQUEST',
  FORBIDDEN: 'admin.error.FORBIDDEN',
  RATE_LIMITED: 'auth.error.RATE_LIMITED',
}

/** The text for a refused recording of money, or money records that could not be shown. */
export function financeErrorMessage(error: unknown): MessageKey {
  return known(FINANCE_MESSAGE_BY_CODE, error) ?? 'auth.error.unknown'
}

/** The text for a refused change to an order, or an order that could not be shown. */
export function orderDeskErrorMessage(error: unknown): MessageKey {
  return known(ORDER_MESSAGE_BY_CODE, error) ?? 'auth.error.unknown'
}
