import { orderSchema, type Order } from '@/features/checkout/model'
import { getJson, postJson } from '@/shared/api/http'
import {
  currentPaymentSchema,
  paymentCheckoutSchema,
  type CurrentPayment,
  type PaymentCheckout,
} from './model'

const BASE = '/api/account/payment-checkouts'

export function fetchCurrentPayment(signal?: AbortSignal): Promise<CurrentPayment> {
  return getJson(BASE, currentPaymentSchema, signal)
}

export function fetchPaymentCheckout(id: string, signal?: AbortSignal): Promise<PaymentCheckout> {
  return getJson(`${BASE}/${id}`, paymentCheckoutSchema, signal)
}

/**
 * Finishes the payment step: the order is created from the confirmed quote. Doing it again
 * returns the same order, so it is safe to repeat after a lost answer.
 */
export function finalizePaymentCheckout(id: string, csrfToken: string): Promise<Order> {
  return postJson(`${BASE}/${id}/finalize`, {}, orderSchema, { csrfToken })
}
