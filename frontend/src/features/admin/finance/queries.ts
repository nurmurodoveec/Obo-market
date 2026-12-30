import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import type { Session } from '@/features/auth/model'
import { ApiError } from '@/shared/api/http'
import { orderDeskKeys } from '../orders/queries'
import {
  fetchCustomerAccount,
  fetchCustomerBalances,
  fetchCustomerPayments,
  fetchOperation,
  fetchOrderFinance,
  record,
  settleOrder,
  type Recording,
} from './api'
import { isOutcomeUnknown, type OrderFinance, type Receipt, type Settlement } from './model'

export const financeKeys = {
  all: ['admin', 'finance'] as const,
  customers: (search: string, page: number) =>
    ['admin', 'finance', 'customers', search, page] as const,
  account: (customerId: string, page: number) =>
    ['admin', 'finance', 'account', customerId, page] as const,
  payments: (customerId: string, page: number) =>
    ['admin', 'finance', 'payments', customerId, page] as const,
  // Under the orders' own key: whatever changes an order has its money read again as well.
  order: (orderId: string) => [...orderDeskKeys.all, 'finance', orderId] as const,
}

/** The API answers a request it could not fit in between others with `FINANCE_BUSY`. */
const whenBusy = (failures: number, error: unknown) =>
  failures < 3 && error instanceof ApiError && error.code === 'FINANCE_BUSY'

export function useCustomerBalances(search: string, page: number) {
  return useQuery({
    queryKey: financeKeys.customers(search, page),
    queryFn: ({ signal }) => fetchCustomerBalances(search, page, signal),
    placeholderData: keepPreviousData,
    retry: whenBusy,
  })
}

export function useCustomerAccount(customerId: string, page: number) {
  return useQuery({
    queryKey: financeKeys.account(customerId, page),
    queryFn: ({ signal }) => fetchCustomerAccount(customerId, page, signal),
    placeholderData: keepPreviousData,
    retry: whenBusy,
  })
}

export function useCustomerPayments(customerId: string, page: number) {
  return useQuery({
    queryKey: financeKeys.payments(customerId, page),
    queryFn: ({ signal }) => fetchCustomerPayments(customerId, page, signal),
    placeholderData: keepPreviousData,
    retry: whenBusy,
  })
}

/** @param enabled false for anyone but the administrator, whom alone the API answers */
export function useOrderFinance(orderId: string, enabled: boolean) {
  return useQuery({
    queryKey: financeKeys.order(orderId),
    queryFn: ({ signal }) => fetchOrderFinance(orderId, signal),
    enabled,
    retry: whenBusy,
  })
}

/** A recording whose answer never came, and which could not be looked up either. */
export class UnknownOutcomeError extends Error {
  constructor() {
    super('The outcome of the recording is unknown')
    this.name = 'UnknownOutcomeError'
  }
}

/**
 * Sends a recording and makes sure of its outcome. When no answer comes, or the API cannot say,
 * what was recorded under the operation's id is looked up: found, the recording was made; not
 * found, it was not, and the first failure stands. Only when that cannot be read either is the
 * outcome unknown, and sending the very same operation again is then the safe way to learn it.
 */
async function recordedFor(send: () => Promise<Receipt>, operationId: string): Promise<Receipt> {
  try {
    return await send()
  } catch (error) {
    if (!isOutcomeUnknown(error)) throw error
    let receipt: Receipt | null
    try {
      receipt = await fetchOperation(operationId)
    } catch {
      throw new UnknownOutcomeError()
    }
    if (receipt) return receipt
    throw error
  }
}

/**
 * One settlement of one order. Whatever the outcome, everything about orders and money is read
 * again: after a success both are out of date, and after a refusal the reason usually is that
 * this screen already was.
 */
export function useSettleOrder(session: Session) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (step: { finance: OrderFinance; settlement: Settlement; operationId: string }) =>
      recordedFor(
        () => settleOrder(step.finance, step.settlement, step.operationId, session),
        step.operationId,
      ),
    onSettled: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: orderDeskKeys.all }),
        queryClient.invalidateQueries({ queryKey: financeKeys.all }),
      ]),
  })
}

/**
 * One recording about a customer's debt or a payment. As with a settlement, everything about
 * orders and money is read again whatever the outcome.
 */
export function useRecord(session: Session) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (recording: Recording) =>
      recordedFor(() => record(recording, session), recording.body.operationId),
    onSettled: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: orderDeskKeys.all }),
        queryClient.invalidateQueries({ queryKey: financeKeys.all }),
      ]),
  })
}
