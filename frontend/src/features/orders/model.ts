import { z } from 'zod'
import { saleUnitSchema } from '@/features/catalog/model'
import { DELIVERY_METHODS, orderSchema } from '@/features/checkout/model'

/** Contract: api/openapi/ordering.yaml, a customer's orders. */
const uzsSchema = z.string().regex(/^[1-9][0-9]{0,18}$/)

export const orderSummarySchema = orderSchema.omit({ publicToken: true }).extend({
  /** Who placed it: the customer on the site, or the shop on their behalf. */
  origin: z.enum(['GUEST', 'CUSTOMER', 'EMPLOYEE', 'ADMIN']),
})
export type OrderSummary = z.infer<typeof orderSummarySchema>

export const orderListSchema = z.object({
  items: z.array(orderSummarySchema),
  pagination: z.object({
    page: z.number().int().positive(),
    limit: z.number().int().positive(),
    total: z.number().int().nonnegative(),
    totalPages: z.number().int().nonnegative(),
  }),
})
export type OrderList = z.infer<typeof orderListSchema>

/** A line with the product as it was when the order was placed. */
export const orderItemSchema = z.object({
  productId: z.uuid(),
  sku: z.string(),
  nameRu: z.string(),
  nameUz: z.string(),
  unit: saleUnitSchema,
  quantity: z.number().int().positive(),
  unitPriceUzs: uzsSchema,
  lineTotalUzs: uzsSchema,
  /** How much of it the shop has handed over so far. */
  fulfilledQuantity: z.number().int().nonnegative(),
})
export type OrderItem = z.infer<typeof orderItemSchema>

export const orderDetailSchema = z.object({
  item: orderSummarySchema.extend({
    fulfillment: z.object({
      deliveryMethod: z.enum(DELIVERY_METHODS),
      contactName: z.string(),
      contactPhone: z.string().nullable(),
      carNumber: z.string().nullable(),
      deliveryAddress: z.string().nullable(),
      deliveryDetails: z.string().nullable(),
      note: z.string().nullable(),
    }),
    items: z.array(orderItemSchema).min(1),
  }),
})
export type OrderDetail = z.infer<typeof orderDetailSchema>['item']

/** Whether an order can be paid by the shop's payment QR right now. */
export const orderQrSchema = z.discriminatedUnion('available', [
  z.object({
    available: z.literal(true),
    asset: z.object({ id: z.uuid(), width: z.number().int(), height: z.number().int() }),
  }),
  z.object({ available: z.literal(false) }),
])
export type OrderQr = z.infer<typeof orderQrSchema>

export const PAGE_SIZE = 10

/** Where the browser loads an order's payment QR image from. */
export function orderQrImageUrl(
  orderId: string,
  assetId: string,
  kind: 'image' | 'download' = 'image',
): string {
  return `/api/account/orders/${orderId}/payment-qr/${kind}/${assetId}`
}
