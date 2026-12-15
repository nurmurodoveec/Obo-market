import type { ContextSource } from '@/features/cart/api'
import type { Quote } from '@/features/cart/model'
import type { CartLine } from '@/features/cart/store'
import { ApiError } from '@/shared/api/http'
import { quoteForOrder, submitOrder, type Attempt } from './api'
import type { Fulfillment, Order } from './model'

/** How an attempt to place an order ended, as far as this browser can tell. */
export type Outcome =
  | { kind: 'placed'; order: Order }
  /** The offer differs from what the buyer was looking at: they review it and confirm again. */
  | { kind: 'changed'; quote: Quote }
  /** Some lines cannot be bought; the cart has to change first. */
  | { kind: 'cart'; quote: Quote }
  /** The customer pays first; `id` names the payment step. */
  | { kind: 'payment'; id: string }
  /** The request may or may not have arrived. Only repeating this very attempt is safe. */
  | { kind: 'unknown'; attempt: Attempt }
  /** Nothing was ordered. */
  | { kind: 'refused'; reason: Refusal }

/** `qr`: the customer expected to pay by QR, and the shop has switched it off since. */
export type Refusal = 'expired' | 'busy' | 'phone' | 'qr' | 'failed'

/** What a quote offers, reduced to what the buyer agrees to. */
export function offerOf(quote: Quote): string {
  return JSON.stringify([
    quote.totalUzs,
    quote.items.map((item) => [
      item.productId,
      item.unit,
      item.quantity,
      item.status,
      item.lineTotalUzs,
    ]),
  ])
}

interface Request {
  lines: readonly CartLine[]
  fulfillment: Fulfillment
  /** The quote on the buyer's screen when they pressed the button. */
  shown: Quote
  context: ContextSource
  /** The customer was told they pay by QR first; see {@link Attempt.requirePaymentQr}. */
  payFirst?: boolean
  /**
   * Called with the attempt just before it is sent and with null once its result is known, so
   * the attempt survives a reload while its result is not.
   */
  remember: (attempt: Attempt | null) => void
  newRequestKey?: () => string
}

/**
 * Places the order the buyer is looking at. The cart is quoted once more with the fulfillment
 * details; it is submitted only if that quote offers exactly what was on screen.
 */
export async function placeOrder({
  lines,
  fulfillment,
  shown,
  context,
  payFirst = false,
  remember,
  newRequestKey = () => crypto.randomUUID(),
}: Request): Promise<Outcome> {
  let quote: Quote
  let csrfToken: string
  try {
    ;({ quote, csrfToken } = await quoteForOrder(lines, fulfillment, context))
  } catch (error) {
    // Quoting orders nothing, so even an unanswered request is safe to simply try again.
    return { kind: 'refused', reason: reasonOf(error) ?? 'failed' }
  }
  if (!quote.canSubmit || quote.quoteToken === null) return { kind: 'cart', quote }
  if (offerOf(quote) !== offerOf(shown)) return { kind: 'changed', quote }
  const attempt: Attempt = {
    quoteToken: quote.quoteToken,
    requestKey: newRequestKey(),
    ...(payFirst ? { requirePaymentQr: true } : {}),
  }
  remember(attempt)
  return send(attempt, csrfToken, remember)
}

/** Sends an attempt whose result never arrived once more, under the buyer's current context. */
export async function retryAttempt(
  attempt: Attempt,
  context: ContextSource,
  remember: (attempt: Attempt | null) => void,
): Promise<Outcome> {
  let csrfToken: string
  try {
    ;({ csrfToken } = await context.current())
  } catch {
    return { kind: 'unknown', attempt }
  }
  return send(attempt, csrfToken, remember)
}

async function send(
  attempt: Attempt,
  csrfToken: string,
  remember: (attempt: Attempt | null) => void,
): Promise<Outcome> {
  let outcome: Outcome
  try {
    const result = await submitOrder(attempt, csrfToken)
    if (result.outcome === 'ORDER') outcome = { kind: 'placed', order: result.order }
    else if (result.outcome === 'PAYMENT') outcome = { kind: 'payment', id: result.id }
    else if (result.quote.canSubmit) outcome = { kind: 'changed', quote: result.quote }
    else outcome = { kind: 'cart', quote: result.quote }
  } catch (error) {
    const reason = reasonOf(error)
    if (reason === null) return { kind: 'unknown', attempt }
    outcome = { kind: 'refused', reason }
  }
  remember(null)
  return outcome
}

const EXPIRED = new Set([
  'QUOTE_EXPIRED',
  'QUOTE_INVALID',
  'NOT_FOUND',
  'CSRF_INVALID',
  'CHECKOUT_CONTEXT_REQUIRED',
  'IDEMPOTENCY_CONFLICT',
])

/**
 * Why the API refused, or null when it is not known whether the request was carried out: no
 * answer at all, a server failure, "busy, retry the same request", or an answer that cannot
 * be read.
 */
function reasonOf(error: unknown): Refusal | null {
  if (!(error instanceof ApiError)) return null
  if (error.status >= 500 || error.code === 'ORDER_BUSY') return null
  if (error.code === 'INVALID_RESPONSE' || error.code === 'REQUEST_FAILED') return null
  if (error.code === 'RATE_LIMITED') return 'busy'
  if (error.code === 'INVALID_PHONE') return 'phone'
  if (error.code === 'PAYMENT_QR_UNAVAILABLE') return 'qr'
  return EXPIRED.has(error.code) ? 'expired' : 'failed'
}
