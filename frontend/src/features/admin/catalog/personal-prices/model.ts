import { z } from 'zod'
import { saleUnitSchema, type SaleUnit } from '@/features/catalog/model'
import { readAmount, type ManagedProduct } from '../model'

/** Contract of personal prices (see /api/openapi/catalog.yaml, `price-overrides`). */
export const personalPriceSchema = z.object({
  id: z.uuid(),
  /** The customer's profile, not the account they sign in with. */
  customerId: z.uuid(),
  productId: z.uuid(),
  unit: saleUnitSchema,
  priceUzs: z.string().regex(/^[1-9][0-9]{0,18}$/),
  /** Sent back with a change. */
  version: z.number().int().positive(),
})
export type PersonalPrice = z.infer<typeof personalPriceSchema>

export const personalPriceListSchema = z.object({ items: z.array(personalPriceSchema) })
export const personalPriceResultSchema = z.object({ item: personalPriceSchema })

type Packaged = Pick<ManagedProduct, 'packType' | 'piecesPerBox' | 'piecesPerBlock'>

/**
 * The least a package may be agreed for, in so'm, or nothing when any price will do.
 *
 * A piece's price is worked out from the package that holds the pieces directly (the block of a
 * type-A product, the box of a type-B one), rounded half up; the API refuses a price under half
 * a so'm a piece, which would round to nothing. Saying the least here saves the round trip.
 */
export function leastPrice(product: Packaged, unit: SaleUnit): bigint | null {
  const pieces =
    product.packType === 'A'
      ? unit === 'BLOCK'
        ? product.piecesPerBlock
        : null
      : unit === 'BOX'
        ? product.piecesPerBox
        : null
  return pieces === null ? null : BigInt(Math.ceil(pieces / 2))
}

export type ReadPrice =
  | { amount: bigint }
  | { problem: 'admin.prices.problem.amount' }
  | { problem: 'admin.prices.problem.tooLow'; least: bigint }

/** A price as typed, checked the way the API will check it. */
export function readPrice(typed: string, product: Packaged, unit: SaleUnit): ReadPrice {
  const amount = readAmount(typed)
  if (amount === null) return { problem: 'admin.prices.problem.amount' }
  const least = leastPrice(product, unit)
  if (least !== null && amount < least) return { problem: 'admin.prices.problem.tooLow', least }
  return { amount }
}
