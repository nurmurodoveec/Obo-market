import type { Session } from '@/features/auth/model'
import { getJson, postJson } from '@/shared/api/http'
import {
  normalizeFilter,
  overviewSchema,
  PAGE_SIZE,
  staffOrderPageSchema,
  staffOrderResultSchema,
  type LineChange,
  type OrderFilter,
  type OrderStatus,
  type Overview,
  type StaffOrder,
  type StaffOrderPage,
} from './model'

const ORDERS = '/api/admin/orders'
const one = (id: string) => `${ORDERS}/${encodeURIComponent(id)}`

export function fetchStaffOrders(
  filter: OrderFilter,
  signal?: AbortSignal,
): Promise<StaffOrderPage> {
  const { status, sort, query, page } = normalizeFilter(filter)
  const params = new URLSearchParams({ page: String(page), limit: String(PAGE_SIZE) })
  if (status) params.set('status', status)
  if (sort !== 'created_desc') params.set('sort', sort)
  if (query) params.set('search', query)
  return getJson(`${ORDERS}?${params}`, staffOrderPageSchema, signal)
}

export async function fetchStaffOrder(id: string, signal?: AbortSignal): Promise<StaffOrder> {
  return (await getJson(one(id), staffOrderResultSchema, signal)).item
}

/** The order as its packing sheet shows it; refused until the order is confirmed. */
export async function fetchOrderSheet(id: string, signal?: AbortSignal): Promise<StaffOrder> {
  return (await getJson(`${one(id)}/print`, staffOrderResultSchema, signal)).item
}

export async function fetchOverview(signal?: AbortSignal): Promise<Overview> {
  return (await getJson('/api/admin/overview', overviewSchema, signal)).item
}

/**
 * Gives an order its next status, or cancels it. The API is told which version of the order this
 * screen was showing and refuses with `ORDER_STALE` when it has changed since.
 *
 * @param reason why; the API requires one for a cancellation
 */
export async function moveOrder(
  order: StaffOrder,
  status: OrderStatus,
  reason: string | null,
  session: Session,
): Promise<StaffOrder> {
  const body = { expectedVersion: order.version, status, ...(reason ? { reason } : {}) }
  const options = { csrfToken: session.csrfToken }
  return (await postJson(`${one(order.id)}/transitions`, body, staffOrderResultSchema, options))
    .item
}

/**
 * Changes how many of each line are ordered and gathered. Every line the order has is named, as
 * the API requires; it refuses with `ORDER_STALE` when the order has changed since this screen
 * read it.
 *
 * @param reason why; the API keeps it with the order's new revision
 */
export async function correctOrder(
  order: StaffOrder,
  reason: string,
  lines: readonly LineChange[],
  session: Session,
): Promise<StaffOrder> {
  const body = { expectedVersion: order.version, reason, items: lines }
  const options = { csrfToken: session.csrfToken }
  return (await postJson(`${one(order.id)}/corrections`, body, staffOrderResultSchema, options))
    .item
}
