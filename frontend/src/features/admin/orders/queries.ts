import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import type { Session } from '@/features/auth/model'
import { ApiError } from '@/shared/api/http'
import {
  correctOrder,
  fetchOrderSheet,
  fetchOverview,
  fetchStaffOrder,
  fetchStaffOrders,
  moveOrder,
} from './api'
import {
  normalizeFilter,
  type LineChange,
  type OrderFilter,
  type OrderStatus,
  type StaffOrder,
} from './model'

export const orderDeskKeys = {
  all: ['admin', 'orders'] as const,
  list: (filter: OrderFilter) => ['admin', 'orders', 'list', normalizeFilter(filter)] as const,
  overview: ['admin', 'orders', 'overview'] as const,
  order: (id: string) => ['admin', 'orders', 'one', id] as const,
  sheet: (id: string) => ['admin', 'orders', 'sheet', id] as const,
}

/** The API answers a request it could not fit in between others with `ORDER_BUSY`. */
const whenBusy = (failures: number, error: unknown) =>
  failures < 3 && error instanceof ApiError && error.code === 'ORDER_BUSY'

export function useStaffOrders(filter: OrderFilter) {
  return useQuery({
    queryKey: orderDeskKeys.list(filter),
    queryFn: ({ signal }) => fetchStaffOrders(filter, signal),
    placeholderData: keepPreviousData,
    retry: whenBusy,
    // Orders arrive from the shop and are moved by other staff.
    staleTime: 10_000,
  })
}

/** @param enabled false for anyone but the administrator, whom alone the API answers */
export function useOverview(enabled: boolean) {
  return useQuery({
    queryKey: orderDeskKeys.overview,
    queryFn: ({ signal }) => fetchOverview(signal),
    enabled,
    retry: whenBusy,
    staleTime: 10_000,
  })
}

export function useStaffOrder(id: string) {
  return useQuery({
    queryKey: orderDeskKeys.order(id),
    queryFn: ({ signal }) => fetchStaffOrder(id, signal),
    retry: whenBusy,
  })
}

export function useOrderSheet(id: string) {
  return useQuery({
    queryKey: orderDeskKeys.sheet(id),
    queryFn: ({ signal }) => fetchOrderSheet(id, signal),
    retry: whenBusy,
  })
}

/**
 * One step of one order. Whatever the outcome everything about orders is read again, and the
 * change is not over until it has been: after a success the lists and the order are out of date,
 * and after a refusal the reason usually is that this screen already was.
 */
export function useMoveOrder(session: Session) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (step: { order: StaffOrder; status: OrderStatus; reason: string | null }) =>
      moveOrder(step.order, step.status, step.reason, session),
    onSettled: () => queryClient.invalidateQueries({ queryKey: orderDeskKeys.all }),
  })
}

/** One correction of one order; everything about orders is read again afterwards, as for a step. */
export function useCorrectOrder(session: Session) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (change: { order: StaffOrder; reason: string; lines: readonly LineChange[] }) =>
      correctOrder(change.order, change.reason, change.lines, session),
    onSettled: () => queryClient.invalidateQueries({ queryKey: orderDeskKeys.all }),
  })
}
