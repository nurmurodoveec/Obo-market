import { z } from 'zod'
import { quoteSchema } from '@/features/cart/model'

/** Contract: api/openapi/ordering.yaml, the payment step. */

/**
 * Who the shop's payment QR pays. Shown next to the QR so the customer can compare it with the
 * recipient their banking app displays before they confirm the transfer.
 */
export const PAYMENT_RECIPIENT = 'PLADIS MAX'

export const currentPaymentSchema = z.object({
  /** The customer's open payment step, if they have one. */
  id: z.uuid().nullable(),
  /** Whether a new checkout goes through the payment step. */
  qrEnabled: z.boolean(),
})
export type CurrentPayment = z.infer<typeof currentPaymentSchema>

export const paymentCheckoutSchema = z.object({
  id: z.uuid(),
  /** The reference to pay under; it becomes the order number. */
  number: z.string().regex(/^OBO-[0-9A-F]{32}$/),
  createdAt: z.iso.datetime(),
  expiresAt: z.iso.datetime(),
  status: z.enum(['PENDING', 'EXPIRED', 'FINALIZED']),
  quote: quoteSchema,
  /** The QR image; null when it can no longer be shown. */
  asset: z.object({ id: z.uuid(), width: z.number().int(), height: z.number().int() }).nullable(),
})
export type PaymentCheckout = z.infer<typeof paymentCheckoutSchema>

/** Where the browser loads a step's QR image from. */
export function qrImageUrl(
  step: Pick<PaymentCheckout, 'id'>,
  assetId: string,
  kind: 'image' | 'download' = 'image',
): string {
  return `/api/account/payment-checkouts/${step.id}/${kind}/${assetId}`
}
