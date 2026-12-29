import type { Session } from '@/features/auth/model'
import { ApiError, getJson, postJson } from '@/shared/api/http'
import {
  customerAccountSchema,
  customerBalancesSchema,
  customerPaymentsSchema,
  orderFinanceResultSchema,
  PAGE_SIZE,
  receiptSchema,
  type CustomerAccount,
  type CustomerBalances,
  type CustomerPayments,
  type OrderFinance,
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
