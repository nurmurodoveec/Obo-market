import { z } from 'zod'
import type { Attempt } from './api'
import { orderSchema, type Order } from './model'

/**
 * What checkout keeps for the lifetime of the browser tab. Only tokens and the order's own
 * summary are stored; the buyer's name, phone and address never are.
 */
const ATTEMPT_KEY = 'obo:checkout-attempt:v1'
const PLACED_KEY = 'obo:order-placed:v1'

const attemptSchema = z.object({
  /** The customer's id, or `'guest'`: an attempt is only ever retried by who made it. */
  buyer: z.string().min(1),
  quoteToken: z.string().regex(/^[A-Za-z0-9_-]{43}$/),
  requestKey: z.uuid(),
  requirePaymentQr: z.literal(true).optional(),
})
export type StoredAttempt = z.infer<typeof attemptSchema>

function read<T>(key: string, schema: { safeParse(value: unknown): { data?: T } }): T | null {
  try {
    const raw = sessionStorage.getItem(key)
    return raw === null ? null : (schema.safeParse(JSON.parse(raw)).data ?? null)
  } catch {
    return null
  }
}

function write(key: string, value: unknown): void {
  try {
    if (value === null) sessionStorage.removeItem(key)
    else sessionStorage.setItem(key, JSON.stringify(value))
  } catch {
    // Storage can be unavailable (private mode, full quota); checkout still works without it.
  }
}

/** The submission whose result is not known yet, if `buyer` has one. */
export function readAttempt(buyer: string): Attempt | null {
  const stored = read(ATTEMPT_KEY, attemptSchema)
  if (stored?.buyer !== buyer) return null
  const { quoteToken, requestKey, requirePaymentQr } = stored
  return { quoteToken, requestKey, ...(requirePaymentQr ? { requirePaymentQr } : {}) }
}

export function writeAttempt(buyer: string, attempt: Attempt | null): void {
  write(ATTEMPT_KEY, attempt && { buyer, ...attempt })
}

/** The order this tab placed last, for the confirmation page. */
export function readPlacedOrder(): Order | null {
  return read(PLACED_KEY, orderSchema)
}

export function writePlacedOrder(order: Order | null): void {
  write(PLACED_KEY, order)
}
