import { z } from 'zod'

/** Contract of the public catalog API (see /api/openapi/catalog.yaml). */
const uzs = z.string().regex(/^[1-9][0-9]{0,18}$/)
const positiveInt = z.number().int().positive()

export const saleUnitSchema = z.enum(['BOX', 'BLOCK', 'PIECE'])
export type SaleUnit = z.infer<typeof saleUnitSchema>

export const categorySchema = z.object({
  id: z.uuid(),
  nameRu: z.string(),
  nameUz: z.string(),
  nameUzc: z.string().nullish(),
  nameEn: z.string().nullish(),
  sortOrder: z.number().int(),
})
export type Category = z.infer<typeof categorySchema>

export const productSchema = z.object({
  id: z.uuid(),
  sku: z.string().min(1),
  barcode: z.string().nullable(),
  categoryId: z.uuid(),
  nameRu: z.string(),
  nameUz: z.string(),
  nameUzc: z.string().nullish(),
  nameEn: z.string().nullish(),
  descriptionRu: z.string().nullable(),
  descriptionUz: z.string().nullable(),
  /** A: box -> block -> piece (box and block are sold). B: box -> piece (box and piece are sold). */
  packType: z.enum(['A', 'B']),
  piecesPerBox: positiveInt,
  blocksPerBox: positiveInt.nullable(),
  piecesPerBlock: positiveInt.nullable(),
  imageUrl: z.string().nullable(),
  pricing: z.object({
    currency: z.literal('UZS'),
    prices: z
      .array(z.object({ unit: saleUnitSchema, priceUzs: uzs }))
      .min(1)
      .max(2),
    informationalPiecePriceUzs: uzs,
  }),
})
export type Product = z.infer<typeof productSchema>

export const paginationSchema = z.object({
  page: positiveInt,
  limit: positiveInt,
  total: z.number().int().nonnegative(),
  totalPages: z.number().int().nonnegative(),
})

export const categoryListSchema = z.object({ items: z.array(categorySchema) })
export const productPageSchema = z.object({
  items: z.array(productSchema),
  pagination: paginationSchema,
})
export const productResponseSchema = z.object({ item: productSchema })
export type ProductPage = z.infer<typeof productPageSchema>
