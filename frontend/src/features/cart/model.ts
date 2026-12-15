import { z } from 'zod'
import { saleUnitSchema } from '@/features/catalog/model'

/** Contract: api/openapi/ordering.yaml. */
const tokenSchema = z.string().regex(/^[A-Za-z0-9_-]{43}$/)
const uzsSchema = z.string().regex(/^[1-9][0-9]{0,18}$/)

export const checkoutContextSchema = z.object({
  audience: z.enum(['GUEST', 'CUSTOMER']),
  csrfToken: tokenSchema,
  expiresAt: z.iso.datetime(),
})
export type CheckoutContext = z.infer<typeof checkoutContextSchema>

export const quoteItemSchema = z.object({
  productId: z.uuid(),
  unit: saleUnitSchema,
  quantity: z.number().int().positive(),
  status: z.enum(['AVAILABLE', 'UNAVAILABLE', 'UNSUPPORTED_UNIT']),
  sku: z.string().nullable(),
  nameRu: z.string().nullable(),
  nameUz: z.string().nullable(),
  packType: z.enum(['A', 'B']).nullable(),
  piecesPerBox: z.number().int().nullable(),
  blocksPerBox: z.number().int().nullable(),
  piecesPerBlock: z.number().int().nullable(),
  unitPriceUzs: uzsSchema.nullable(),
  lineTotalUzs: uzsSchema.nullable(),
})
export type QuoteItem = z.infer<typeof quoteItemSchema>

export const quoteSchema = z.object({
  items: z.array(quoteItemSchema).min(1),
  currency: z.literal('UZS'),
  totalUzs: z.string().regex(/^(0|[1-9][0-9]{0,18})$/),
  canSubmit: z.boolean(),
  quoteToken: tokenSchema.nullable(),
  expiresAt: z.iso.datetime().nullable(),
})
export type Quote = z.infer<typeof quoteSchema>
