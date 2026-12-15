import { ApiError, getJson, postJson } from '@/shared/api/http'
import { checkoutContextSchema, quoteSchema, type CheckoutContext, type Quote } from './model'
import type { CartLine } from './store'

export function fetchCheckoutContext(signal?: AbortSignal): Promise<CheckoutContext> {
  return getJson('/api/orders/context', checkoutContextSchema, signal)
}

/** Whether a request failed only because the checkout context is gone or was replaced. */
export function isStaleContext(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    (error.code === 'CHECKOUT_CONTEXT_REQUIRED' || error.code === 'CSRF_INVALID')
  )
}

export interface ContextSource {
  /** The context this browser already holds, fetched once. */
  current: () => Promise<CheckoutContext>
  /** A fresh context from the API. */
  renewed: () => Promise<CheckoutContext>
}

/**
 * Runs a checkout request under the browser's checkout context. A context expires after a day
 * and changes on sign-in or sign-out, so a request refused for that reason is sent again once
 * with a fresh context.
 */
export async function withCheckoutContext<T>(
  context: ContextSource,
  request: (context: CheckoutContext) => Promise<T>,
): Promise<T> {
  try {
    return await request(await context.current())
  } catch (error) {
    if (!isStaleContext(error)) throw error
    return request(await context.renewed())
  }
}

/** Prices the cart on the server. */
export function quoteCart(
  lines: readonly CartLine[],
  context: ContextSource,
  signal?: AbortSignal,
): Promise<Quote> {
  return withCheckoutContext(context, ({ csrfToken }) =>
    postJson('/api/orders/quote', { items: lines }, quoteSchema, { csrfToken, signal }),
  )
}
