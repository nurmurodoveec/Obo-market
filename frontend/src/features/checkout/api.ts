import { withCheckoutContext, type ContextSource } from '@/features/cart/api'
import { quoteSchema, type Quote } from '@/features/cart/model'
import type { CartLine } from '@/features/cart/store'
import { postJson } from '@/shared/api/http'
import {
  guestOrderSchema,
  submitResultSchema,
  type Fulfillment,
  type GuestOrder,
  type SubmitResult,
} from './model'

/**
 * Prices the cart together with the fulfillment details. When every line can be bought, the
 * quote comes back with a token that can be submitted as an order for fifteen minutes.
 *
 * @returns the quote and the CSRF token of the context it was made under
 */
export function quoteForOrder(
  lines: readonly CartLine[],
  fulfillment: Fulfillment,
  context: ContextSource,
): Promise<{ quote: Quote; csrfToken: string }> {
  return withCheckoutContext(context, async ({ csrfToken }) => ({
    quote: await postJson('/api/orders/quote', { items: lines, fulfillment }, quoteSchema, {
      csrfToken,
    }),
    csrfToken,
  }))
}

/** One attempt to turn a quote into an order. Sending it again never creates a second order. */
export interface Attempt {
  quoteToken: string
  /** Chosen once per attempt; a retry must reuse it. */
  requestKey: string
  /**
   * Set when the customer was told they would pay by QR first: the order must then never be
   * created without that step, even if the shop switched the QR off in the meantime.
   */
  requirePaymentQr?: true
}

export function submitOrder(attempt: Attempt, csrfToken: string): Promise<SubmitResult> {
  return postJson('/api/orders', attempt, submitResultSchema, { csrfToken })
}

/** A guest's order as it is now, by the token they were given when they placed it. */
export function fetchGuestOrder(token: string, signal?: AbortSignal): Promise<GuestOrder> {
  return postJson('/api/orders/public', { token }, guestOrderSchema, { signal })
}
