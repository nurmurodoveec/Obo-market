import { z } from 'zod'
import { saleUnitSchema } from '@/features/catalog/model'
import { DELIVERY_METHODS } from '@/features/checkout/model'

/** Contract: api/openapi/ordering.yaml, orders for the staff who handle them. */
const uzsSchema = z.string().regex(/^[1-9][0-9]{0,18}$/)
const amountSchema = z.string().regex(/^(0|[1-9][0-9]{0,18})$/)
const version = z.number().int().positive()

export const ORDER_STATUSES = [
  'NEW',
  'CONFIRMED',
  'PREPARING',
  'READY',
  'DELIVERING',
  'COMPLETED',
  'CANCELLED',
  'PICKING',
  'ISSUED',
] as const
export type OrderStatus = (typeof ORDER_STATUSES)[number]
/** The statuses an order of this shop goes through, in order, then the one it can end in. */
export const LISTED_STATUSES = [
  'NEW',
  'CONFIRMED',
  'PREPARING',
  'READY',
  'DELIVERING',
  'COMPLETED',
  'CANCELLED',
] as const satisfies readonly OrderStatus[]

const customerSchema = z.object({
  id: z.uuid(),
  displayName: z.string(),
  phone: z.string().nullable(),
})

const summaryShape = {
  id: z.uuid(),
  number: z.string(),
  totalUzs: uzsSchema,
  deliveryMethod: z.enum(DELIVERY_METHODS),
  status: z.enum(ORDER_STATUSES),
  createdAt: z.iso.datetime(),
  origin: z.enum(['GUEST', 'CUSTOMER', 'EMPLOYEE', 'ADMIN']),
  /** Sent back with a change: the API refuses one decided on an older version. */
  version,
  updatedAt: z.iso.datetime(),
  customer: customerSchema.nullable(),
}

export const staffOrderSummarySchema = z.object({
  ...summaryShape,
  contactName: z.string(),
  contactPhone: z.string().nullable(),
  /** What was paid and what is still owed; only the administrator is told. */
  paidUzs: amountSchema.optional(),
  remainingUzs: amountSchema.optional(),
})
export type StaffOrderSummary = z.infer<typeof staffOrderSummarySchema>

export const staffOrderPageSchema = z.object({
  items: z.array(staffOrderSummarySchema),
  pagination: z.object({
    page: z.number().int().positive(),
    limit: z.number().int().positive(),
    total: z.number().int().nonnegative(),
    totalPages: z.number().int().nonnegative(),
  }),
})
export type StaffOrderPage = z.infer<typeof staffOrderPageSchema>

/** A line with the product as it was when the order was placed. */
const lineSchema = z.object({
  position: z.number().int().positive(),
  sku: z.string(),
  nameRu: z.string(),
  nameUz: z.string(),
  piecesPerBox: z.number().int().positive(),
  unit: saleUnitSchema,
  quantity: z.number().int().positive(),
  unitPriceUzs: uzsSchema,
  lineTotalUzs: uzsSchema,
  /** How much of it has been gathered, and from where. */
  fulfilledQuantity: z.number().int().nonnegative(),
  fulfillmentSource: z.enum(['STORE', 'WAREHOUSE', 'BOTH']).nullable(),
})
export type StaffOrderLine = z.infer<typeof lineSchema>

const actorSchema = z.object({ id: z.uuid(), role: z.string(), label: z.string() })

const eventSchema = z.object({
  id: z.uuid(),
  action: z.string(),
  fromStatus: z.enum(ORDER_STATUSES).nullable(),
  toStatus: z.enum(ORDER_STATUSES).nullable(),
  reason: z.string().nullable(),
  createdAt: z.iso.datetime(),
  actor: actorSchema.nullable(),
})
export type StaffOrderEvent = z.infer<typeof eventSchema>

export const staffOrderSchema = z.object({
  ...summaryShape,
  inventoryWorkflow: z.enum(['LEGACY', 'V5']),
  requestedAt: z.iso.datetime().nullable(),
  fulfillment: z.object({
    contactName: z.string(),
    contactPhone: z.string().nullable(),
    carNumber: z.string().nullable(),
    deliveryAddress: z.string().nullable(),
    deliveryDetails: z.string().nullable(),
    note: z.string().nullable(),
  }),
  items: z.array(lineSchema).min(1),
  events: z.array(eventSchema),
})
export type StaffOrder = z.infer<typeof staffOrderSchema>

export const staffOrderResultSchema = z.object({ item: staffOrderSchema })

/** How many orders wait at each step; for the administrator. */
export const overviewSchema = z.object({
  item: z.object({
    newOrders: z.number().int().nonnegative(),
    confirmedOrders: z.number().int().nonnegative(),
    preparingOrders: z.number().int().nonnegative(),
    readyOrders: z.number().int().nonnegative(),
  }),
})
export type Overview = z.infer<typeof overviewSchema>['item']

export const ORDER_SORTS = ['created_desc', 'created_asc', 'total_desc', 'total_asc'] as const
export type OrderSort = (typeof ORDER_SORTS)[number]

export interface OrderFilter {
  status: OrderStatus | null
  sort: OrderSort
  query: string
  page: number
}

export const PAGE_SIZE = 24

export function normalizeFilter(filter: OrderFilter): OrderFilter {
  return {
    ...filter,
    query: filter.query.trim().slice(0, 160),
    page: Math.max(1, Math.trunc(filter.page) || 1),
  }
}

/** The statuses an order is moved forward to. */
export type NextStatus = 'CONFIRMED' | 'PREPARING' | 'READY' | 'DELIVERING' | 'COMPLETED'

const CLOSED: readonly OrderStatus[] = ['COMPLETED', 'CANCELLED', 'ISSUED']

/** Whether nothing more can happen to the order. */
export const isClosed = (order: Pick<StaffOrder, 'status'>) => CLOSED.includes(order.status)

/**
 * The one status the order can move forward to, as the API decides it: confirmed, gathered,
 * ready, then handed over at the shop or sent with a driver first. Orders of the stock workflow
 * are not moved by this system.
 */
export function nextStatus(
  order: Pick<StaffOrder, 'status' | 'deliveryMethod' | 'inventoryWorkflow'>,
): NextStatus | null {
  if (order.inventoryWorkflow !== 'LEGACY') return null
  switch (order.status) {
    case 'NEW':
      return 'CONFIRMED'
    case 'CONFIRMED':
      return 'PREPARING'
    case 'PREPARING':
      return 'READY'
    case 'READY':
      return order.deliveryMethod === 'DRIVER' ? 'DELIVERING' : 'COMPLETED'
    case 'DELIVERING':
      return 'COMPLETED'
    default:
      return null
  }
}

/** Whether every line is fully gathered and says where from; an order is not ready before. */
export const isGathered = (order: Pick<StaffOrder, 'items'>) =>
  order.items.every(
    (line) => line.fulfilledQuantity === line.quantity && line.fulfillmentSource !== null,
  )

/** Whether the sheet an order is gathered from can be printed: once confirmed, unless cancelled. */
export const isPrintable = (order: Pick<StaffOrder, 'status'>) =>
  order.status !== 'NEW' && order.status !== 'CANCELLED'
