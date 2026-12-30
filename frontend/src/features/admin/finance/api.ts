import type { Session } from '@/features/auth/model'
import { ApiError, getJson, postJson } from '@/shared/api/http'
import {
  customerAccountSchema,
  customerBalancesSchema,
  customerPaymentsSchema,
  orderFinanceResultSchema,
  PAGE_SIZE,
  receiptSchema,
  type Correction,
  type CustomerAccount,
  type CustomerBalances,
  type CustomerPayments,
  type DebtPayment,
  type OrderFinance,
  type Payment,
  type Receipt,
  type Settlement,
} from './model'

const FINANCE = '/api/admin/finance'
const paged = (page: number) =>
  new URLSearchParams({ page: String(page), limit: String(PAGE_SIZE) })

export function fetchCustomerBalances(
  search: string,
  page: number,
  signal?: AbortSignal,
): Promise<CustomerBalances> {
  const params = paged(page)
  if (search) params.set('search', search)
  return getJson(`${FINANCE}/customers?${params}`, customerBalancesSchema, signal)
}

export function fetchCustomerAccount(
  customerId: string,
  page: number,
  signal?: AbortSignal,
): Promise<CustomerAccount> {
  const path = `${FINANCE}/customers/${encodeURIComponent(customerId)}?${paged(page)}`
  return getJson(path, customerAccountSchema, signal)
}

export function fetchCustomerPayments(
  customerId: string,
  page: number,
  signal?: AbortSignal,
): Promise<CustomerPayments> {
  const path = `${FINANCE}/customers/${encodeURIComponent(customerId)}/payments?${paged(page)}`
  return getJson(path, customerPaymentsSchema, signal)
}

export async function fetchOrderFinance(
  orderId: string,
  signal?: AbortSignal,
): Promise<OrderFinance> {
  const path = `${FINANCE}/orders/${encodeURIComponent(orderId)}`
  return (await getJson(path, orderFinanceResultSchema, signal)).item
}

/** What an operation recorded, or null when nothing was recorded under its id. */
export async function fetchOperation(operationId: string): Promise<Receipt | null> {
  try {
    return await getJson(`${FINANCE}/operations/${encodeURIComponent(operationId)}`, receiptSchema)
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) return null
    throw error
  }
}

/**
 * Records an order as paid for. The API is told which version and revision of the order the
 * decision was made on and refuses with `ORDER_STALE` when it has changed since.
 *
 * @param operationId made up by the caller; sending the same one again with the same settlement
 *     records nothing more and is answered as the first time
 */
export function settleOrder(
  finance: OrderFinance,
  settlement: Settlement,
  operationId: string,
  session: Session,
): Promise<Receipt> {
  const body = {
    operationId,
    confirmed: true,
    expectedVersion: finance.version,
    expectedRevision: finance.currentRevision,
    ...settlement,
  }
  const path = `${FINANCE}/orders/${encodeURIComponent(finance.orderId)}/settlement`
  return postJson(path, body, receiptSchema, { csrfToken: session.csrfToken })
}

/** One recording about a customer's debt, ready to send: where to, and what. */
export interface Recording {
  path: string
  body: { operationId: string; confirmed: true; expectedVersion: number } & Record<string, unknown>
}
type Account = { id: string; version: number }
const customerPath = (customerId: string, what: string) =>
  `${FINANCE}/customers/${encodeURIComponent(customerId)}/${what}`

/**
 * What a customer owed before these records began. Like every recording here it names the version
 * of the account the decision was made on, and the API refuses it with `FINANCE_STALE` when the
 * account has changed since.
 */
export const openingRecording = (
  customer: Account,
  movement: { amountUzs: string; reason: string },
  operationId: string,
): Recording => ({
  path: customerPath(customer.id, 'opening'),
  body: {
    operationId,
    confirmed: true,
    expectedVersion: customer.version,
    amountUzs: movement.amountUzs,
    reason: movement.reason,
  },
})

/** @param movement its amount below nothing when the customer is to owe less */
export const adjustmentRecording = (
  customer: Account,
  movement: { amountUzs: string; reason: string },
  operationId: string,
): Recording => ({
  ...openingRecording(customer, movement, operationId),
  path: customerPath(customer.id, 'adjustments'),
})

export const debtPaymentRecording = (
  customer: Account,
  payment: DebtPayment,
  operationId: string,
): Recording => ({
  path: customerPath(customer.id, 'payments'),
  body: { operationId, confirmed: true, expectedVersion: customer.version, ...payment },
})

/**
 * @param expectedVersion the version of the customer's account, or of the order for a guest's
 *     payment
 */
export const correctionRecording = (
  payment: Pick<Payment, 'id' | 'correctionRevision'>,
  expectedVersion: number,
  correction: Correction,
  operationId: string,
): Recording => ({
  path: `${FINANCE}/payments/${encodeURIComponent(payment.id)}/corrections`,
  body: {
    operationId,
    confirmed: true,
    expectedVersion,
    expectedCorrectionRevision: payment.correctionRevision,
    ...correction,
  },
})

/** Sends a recording. The same one sent again records nothing more and is answered the same. */
export function record(recording: Recording, session: Session): Promise<Receipt> {
  return postJson(recording.path, recording.body, receiptSchema, { csrfToken: session.csrfToken })
}
