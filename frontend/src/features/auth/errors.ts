import { ApiError } from '@/shared/api/http'
import type { MessageKey } from '@/shared/i18n/messages'
import { own } from '@/shared/lib/own'

const MESSAGE_BY_CODE: Record<string, MessageKey> = {
  INVALID_CREDENTIALS: 'auth.error.INVALID_CREDENTIALS',
  RATE_LIMITED: 'auth.error.RATE_LIMITED',
  INVALID_PHONE: 'auth.error.INVALID_PHONE',
  INVALID_CUSTOMER_PASSWORD: 'auth.error.INVALID_CUSTOMER_PASSWORD',
  BLOCKED_CUSTOMER_PASSWORD: 'auth.error.BLOCKED_CUSTOMER_PASSWORD',
  ACCOUNT_CONFLICT: 'auth.error.ACCOUNT_CONFLICT',
}

/** The text to show for a failed sign-in or registration. Unknown failures get one general text. */
export function authErrorMessage(error: unknown): MessageKey {
  const known = error instanceof ApiError ? own(MESSAGE_BY_CODE, error.code) : undefined
  return known ?? 'auth.error.unknown'
}

/**
 * The text for a failed password change. There the API's "invalid credentials" can only mean
 * the current password, so it gets its own wording.
 */
export function passwordChangeErrorMessage(error: unknown): MessageKey {
  if (error instanceof ApiError && error.code === 'INVALID_CREDENTIALS') {
    return 'account.error.currentPassword'
  }
  return authErrorMessage(error)
}
