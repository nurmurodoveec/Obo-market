import { z } from 'zod'
import { paginationSchema, saleUnitSchema, type SaleUnit } from '@/features/catalog/model'
import type { MessageKey } from '@/shared/i18n/messages'
import { MAX_UZS } from '@/shared/lib/money'

/** Contract of catalog management (see /api/openapi/catalog.yaml, the `/api/admin` paths). */
const uzs = z.string().regex(/^[1-9][0-9]{0,18}$/)
const positiveInt = z.number().int().positive()

export const PACK_TYPES = ['A', 'B'] as const
export type PackType = (typeof PACK_TYPES)[number]

/** The packages a pack type is sold in: the box, and the block (A) or the piece (B). */
export const UNITS_OF: Record<PackType, readonly [SaleUnit, SaleUnit]> = {
  A: ['BOX', 'BLOCK'],
  B: ['BOX', 'PIECE'],
}

/** As stored: a product on sale has its prices, an archived one may have none at all. */
const tierPricesSchema = z.object({
  BOX: uzs.optional(),
  BLOCK: uzs.optional(),
  PIECE: uzs.optional(),
})

export const managedProductSchema = z.object({
  id: z.uuid(),
  sku: z.string().min(1),
  barcode: z.string().nullable(),
  categoryId: z.uuid(),
  nameRu: z.string(),
  nameUz: z.string(),
  nameUzc: z.string().nullable(),
  nameEn: z.string().nullable(),
  descriptionRu: z.string().nullable(),
  descriptionUz: z.string().nullable(),
  packType: z.enum(PACK_TYPES),
  piecesPerBox: positiveInt,
  blocksPerBox: positiveInt.nullable(),
  piecesPerBlock: positiveInt.nullable(),
  imageUrl: z.string().nullable(),
  active: z.boolean(),
  prices: z.object({ retail: tierPricesSchema, wholesale: tierPricesSchema }),
  allowedUnits: z.array(saleUnitSchema).min(1).max(2),
  version: positiveInt,
  createdAt: z.string(),
  updatedAt: z.string(),
})
export type ManagedProduct = z.infer<typeof managedProductSchema>

export const managedProductPageSchema = z.object({
  items: z.array(managedProductSchema),
  pagination: paginationSchema,
})
export type ManagedProductPage = z.infer<typeof managedProductPageSchema>
export const managedProductResultSchema = z.object({ item: managedProductSchema })

export const managedCategorySchema = z.object({
  id: z.uuid(),
  nameRu: z.string(),
  nameUz: z.string(),
  nameUzc: z.string().nullable(),
  nameEn: z.string().nullable(),
  sortOrder: z.number().int().nonnegative(),
  active: z.boolean(),
  version: positiveInt,
  productCount: z.number().int().nonnegative(),
})
export type ManagedCategory = z.infer<typeof managedCategorySchema>
export const managedCategoryListSchema = z.object({ items: z.array(managedCategorySchema) })
export const managedCategoryResultSchema = z.object({ item: managedCategorySchema })

export const doneSchema = z.object({ ok: z.literal(true) })
export const uploadedSchema = z.object({ product: managedProductSchema })

/** The largest picture file that may be uploaded, in bytes. */
export const MAX_PICTURE_BYTES = 5 * 1024 * 1024
/** The kinds of file a product's picture may be uploaded as. */
export const PICTURE_TYPES = 'image/jpeg,image/png,image/webp'

/**
 * The extension of a picture file the API takes, in lower case; nothing for any other file. The
 * API decides what the picture really is from its content; the name only has to end like one.
 */
export function pictureExtension(filename: string): string | null {
  return /\.(jpe?g|png|webp)$/i.exec(filename)?.[1]?.toLowerCase() ?? null
}

export const PRODUCT_PAGE_SIZE = 24
export const ON_SALE_FILTERS = ['all', 'true', 'false'] as const
export type OnSaleFilter = (typeof ON_SALE_FILTERS)[number]

/** Which products the list shows. */
export interface ProductFilter {
  query: string
  /** A category id, or nothing for every category. */
  category: string | null
  /** Every product, only those on sale, or only archived ones. */
  onSale: OnSaleFilter
  page: number
}

export function normalizeProductFilter(filter: ProductFilter): ProductFilter {
  return {
    query: filter.query.trim().slice(0, 200),
    category:
      filter.category && z.uuid().safeParse(filter.category).success ? filter.category : null,
    onSale: filter.onSale,
    page: Number.isSafeInteger(filter.page) && filter.page >= 1 ? filter.page : 1,
  }
}

/**
 * A product as the form holds it: text exactly as typed. The price of the smaller package is
 * the block's for type A and the piece's for type B.
 */
export interface ProductDraft {
  sku: string
  barcode: string
  categoryId: string
  nameRu: string
  nameUz: string
  nameUzc: string
  nameEn: string
  descriptionRu: string
  descriptionUz: string
  packType: PackType
  /** Type B only; for type A it follows from blocks × pieces in a block. */
  piecesPerBox: string
  blocksPerBox: string
  piecesPerBlock: string
  retailBox: string
  retailSmall: string
  wholesaleBox: string
  wholesaleSmall: string
  allowedUnits: SaleUnit[]
  active: boolean
}

const text = (value: number | string | null | undefined) => (value == null ? '' : String(value))

/** The form for a stored product, or an empty one for something new. */
export function draftOf(product: ManagedProduct | null, categoryId = ''): ProductDraft {
  if (!product) {
    return {
      sku: '',
      barcode: '',
      categoryId,
      nameRu: '',
      nameUz: '',
      nameUzc: '',
      nameEn: '',
      descriptionRu: '',
      descriptionUz: '',
      packType: 'B',
      piecesPerBox: '',
      blocksPerBox: '',
      piecesPerBlock: '',
      retailBox: '',
      retailSmall: '',
      wholesaleBox: '',
      wholesaleSmall: '',
      allowedUnits: [...UNITS_OF.B],
      active: true,
    }
  }
  const small = UNITS_OF[product.packType][1]
  return {
    sku: product.sku,
    barcode: text(product.barcode),
    categoryId: product.categoryId,
    nameRu: product.nameRu,
    nameUz: product.nameUz,
    nameUzc: text(product.nameUzc),
    nameEn: text(product.nameEn),
    descriptionRu: text(product.descriptionRu),
    descriptionUz: text(product.descriptionUz),
    packType: product.packType,
    piecesPerBox: product.packType === 'B' ? text(product.piecesPerBox) : '',
    blocksPerBox: text(product.blocksPerBox),
    piecesPerBlock: text(product.piecesPerBlock),
    retailBox: text(product.prices.retail.BOX),
    retailSmall: text(product.prices.retail[small]),
    wholesaleBox: text(product.prices.wholesale.BOX),
    wholesaleSmall: text(product.prices.wholesale[small]),
    allowedUnits: [...product.allowedUnits],
    active: product.active,
  }
}

const MAX_COUNT = 2_147_483_647

/** A whole number from 1 as typed, or nothing when it is not one. */
export function readCount(typed: string): number | null {
  const digits = typed.trim()
  if (!/^[1-9][0-9]{0,9}$/.test(digits)) return null
  const count = Number(digits)
  return count <= MAX_COUNT ? count : null
}

/** An amount of so'm as typed, spaces between the thousands allowed; nothing when it is not one. */
export function readAmount(typed: string): bigint | null {
  const digits = typed.replace(/[\s\u00a0]/g, '')
  if (!/^[1-9][0-9]{0,18}$/.test(digits)) return null
  const amount = BigInt(digits)
  return amount <= MAX_UZS ? amount : null
}

/** How many pieces one box holds, when the packaging is filled in. */
export function piecesInBox(draft: ProductDraft): number | null {
  if (draft.packType === 'B') return readCount(draft.piecesPerBox)
  const blocks = readCount(draft.blocksPerBox)
  const perBlock = readCount(draft.piecesPerBlock)
  if (blocks === null || perBlock === null) return null
  return blocks * perBlock <= MAX_COUNT ? blocks * perBlock : null
}

export type ProductField = keyof ProductDraft
export interface ProductProblem {
  field: ProductField
  message: MessageKey
  /** For the message: the smallest price that still leaves a piece worth one so'm. */
  least?: string
}

/**
 * What the administrator has to put right before the product can be sent, in the order of the
 * form. The API checks all of it again; this only saves a round trip and names the field.
 *
 * @param stored the product being edited, or null for a new one
 */
export function checkProduct(draft: ProductDraft, stored: ManagedProduct | null): ProductProblem[] {
  const problems: ProductProblem[] = []
  const add = (field: ProductField, message: MessageKey, least?: string) =>
    problems.push({ field, message, least })

  if (!draft.sku.trim()) add('sku', 'admin.catalog.problem.required')
  if (!draft.categoryId) add('categoryId', 'admin.catalog.problem.category')
  // A record older than this rule may still lack its Uzbek name; whether it can be saved without
  // one depends on what else changes, and that the API decides.
  if (!draft.nameUz.trim() && (!stored || stored.nameUz.trim())) {
    add('nameUz', 'admin.catalog.problem.nameUz')
  }

  const typeA = draft.packType === 'A'
  if (typeA) {
    if (readCount(draft.blocksPerBox) === null) add('blocksPerBox', 'admin.catalog.problem.count')
    if (readCount(draft.piecesPerBlock) === null) {
      add('piecesPerBlock', 'admin.catalog.problem.count')
    }
    if (
      readCount(draft.blocksPerBox) !== null &&
      readCount(draft.piecesPerBlock) !== null &&
      piecesInBox(draft) === null
    ) {
      add('blocksPerBox', 'admin.catalog.problem.tooMany')
    }
  } else if (readCount(draft.piecesPerBox) === null) {
    add('piecesPerBox', 'admin.catalog.problem.count')
  }

  // A piece's price is worked out from the block (A) or the box (B) and must not round to zero.
  const pieces = typeA ? readCount(draft.piecesPerBlock) : readCount(draft.piecesPerBox)
  const least = pieces === null ? null : BigInt(Math.ceil(pieces / 2))
  for (const tier of ['retail', 'wholesale'] as const) {
    const box = readAmount(draft[`${tier}Box`])
    const small = readAmount(draft[`${tier}Small`])
    if (box === null) add(`${tier}Box`, 'admin.catalog.problem.amount')
    else if (!typeA && least !== null && box < least) {
      add(`${tier}Box`, 'admin.catalog.problem.tooCheap', least.toString())
    }
    if (typeA) {
      if (small === null) add(`${tier}Small`, 'admin.catalog.problem.amount')
      else if (least !== null && small < least) {
        add(`${tier}Small`, 'admin.catalog.problem.tooCheap', least.toString())
      }
    } else if (draft[`${tier}Small`].trim() && small === null) {
      add(`${tier}Small`, 'admin.catalog.problem.amount')
    }
  }

  if (!UNITS_OF[draft.packType].some((unit) => draft.allowedUnits.includes(unit))) {
    add('allowedUnits', 'admin.catalog.problem.units')
  }
  return problems
}

const orNull = (typed: string) => typed.trim() || null

/**
 * The request body for a draft that {@link checkProduct} found nothing wrong with.
 *
 * @param stored the product being edited; its version and, where the choice is the same, its
 *     order of packages are kept
 */
export function productBody(draft: ProductDraft, stored: ManagedProduct | null) {
  const typeA = draft.packType === 'A'
  const small = UNITS_OF[draft.packType][1]
  const prices = (box: string, smaller: string) => {
    const amount = readAmount(smaller)
    return {
      BOX: readAmount(box)?.toString() ?? '',
      ...(amount === null ? {} : { [small]: amount.toString() }),
    }
  }
  const chosen = UNITS_OF[draft.packType].filter((unit) => draft.allowedUnits.includes(unit))
  const sameChoice =
    stored !== null &&
    stored.packType === draft.packType &&
    stored.allowedUnits.length === chosen.length &&
    stored.allowedUnits.every((unit) => chosen.includes(unit))
  return {
    ...(stored ? { version: stored.version } : {}),
    sku: draft.sku.trim(),
    barcode: orNull(draft.barcode),
    categoryId: draft.categoryId,
    nameRu: draft.nameRu.trim(),
    nameUz: draft.nameUz.trim(),
    nameUzc: orNull(draft.nameUzc),
    nameEn: orNull(draft.nameEn),
    descriptionRu: orNull(draft.descriptionRu),
    descriptionUz: orNull(draft.descriptionUz),
    packType: draft.packType,
    piecesPerBox: piecesInBox(draft),
    blocksPerBox: typeA ? readCount(draft.blocksPerBox) : null,
    piecesPerBlock: typeA ? readCount(draft.piecesPerBlock) : null,
    active: draft.active,
    prices: {
      retail: prices(draft.retailBox, draft.retailSmall),
      wholesale: prices(draft.wholesaleBox, draft.wholesaleSmall),
    },
    allowedUnits: sameChoice ? stored.allowedUnits : chosen,
  }
}

/** A category as its form holds it. */
export interface CategoryDraft {
  nameRu: string
  nameUz: string
  nameUzc: string
  nameEn: string
  sortOrder: number
  active: boolean
}

export function categoryBody(draft: CategoryDraft, stored: ManagedCategory | null) {
  return {
    ...(stored ? { version: stored.version } : {}),
    nameRu: draft.nameRu.trim(),
    nameUz: draft.nameUz.trim(),
    nameUzc: orNull(draft.nameUzc),
    nameEn: orNull(draft.nameEn),
    sortOrder: draft.sortOrder,
    active: draft.active,
  }
}
