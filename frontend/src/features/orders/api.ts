import { getJson } from '@/shared/api/http'
import {
  orderDetailSchema,
  orderListSchema,
  orderQrSchema,
  PAGE_SIZE,
  type OrderDetail,
  type OrderList,
  type OrderQr,
} from './model'

const BASE = '/api/account/orders'

export function fetchOrders(
  page: number,
  signal?: AbortSignal,
  limit: number = PAGE_SIZE,
): Promise<OrderList> {
  return getJson(`${BASE}?page=${page}&limit=${limit}`, orderListSchema, signal)
}

export async function fetchOrder(id: string, signal?: AbortSignal): Promise<OrderDetail> {
  return (await getJson(`${BASE}/${id}`, orderDetailSchema, signal)).item
}

export function fetchOrderQr(id: string, signal?: AbortSignal): Promise<OrderQr> {
  return getJson(`${BASE}/${id}/payment-qr`, orderQrSchema, signal)
}
