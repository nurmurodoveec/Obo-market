import { ApiError, getJson, postJson } from '@/shared/api/http'
import { checkoutContextSchema, quoteSchema, type CheckoutContext, type Quote } from './model'
import type { CartLine } from './store'

export function fetchCheckoutContext(signal?: AbortSignal): Promise<CheckoutContext> {
  return getJson('/api/orders/context', checkoutContextSchema, signal)
}

/** Whether a quote failed only because the checkout context is gone or was replaced. */
function isStaleContext(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    (error.code === 'CHECKOUT_CONTEXT_REQUIRED' || error.code === 'CSRF_INVALID')
  )
}

interface ContextSource {
  /** The context this browser already holds, fetched once. */
  current: () => Promise<CheckoutContext>
  /** A fresh context from the API. */
  renewed: () => Promise<CheckoutContext>
}

/**
 * Prices the cart on the server. A context expires after a day and changes on sign-in or
 * sign-out, so a quote refused for that reason is asked again once with a fresh context.
 */
export async function quoteCart(
  lines: readonly CartLine[],
  context: ContextSource,
  signal?: AbortSignal,
): Promise<Quote> {
  const ask = ({ csrfToken }: CheckoutContext) =>
    postJson('/api/orders/quote', { items: lines }, quoteSchema, { csrfToken, signal })
  try {
    return await ask(await context.current())
  } catch (error) {
    if (!isStaleContext(error)) throw error
    return ask(await context.renewed())
  }
}
