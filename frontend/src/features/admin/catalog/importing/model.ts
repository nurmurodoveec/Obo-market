import { z } from 'zod'
import type { MessageKey } from '@/shared/i18n/messages'
import { own } from '@/shared/lib/own'

/** The largest file the API reads, in bytes. */
export const MAX_IMPORT_BYTES = 5 * 1024 * 1024
/** What the file picker offers. The API goes by how the name ends, and so does the browser. */
export const IMPORT_FILE_TYPES = '.csv,.xlsx'
export type ImportFileKind = 'csv' | 'xlsx'

/** The kind of file an import can be read from, by its name; nothing for any other file. */
export function importFileKind(filename: string): ImportFileKind | null {
  const ending = /\.(csv|xlsx)$/i.exec(filename)?.[1]?.toLowerCase()
  return ending === 'csv' || ending === 'xlsx' ? ending : null
}

const count = z.number().int().nonnegative()
const name = z.string().nullable()

const rowProblemSchema = z.object({ field: z.string(), code: z.string() })
export type RowProblem = z.infer<typeof rowProblemSchema>

const reviewedRowSchema = z.object({
  /** The line's number in the file, as a spreadsheet shows it. */
  row: z.number().int().positive(),
  sku: z.string(),
  action: z.enum(['CREATE', 'UPDATE', 'ERROR']),
  errors: z.array(rowProblemSchema),
  /** What would be saved, with the names the stored product keeps; left out for a refused row. */
  product: z.object({ nameUz: name, nameUzc: name, nameRu: name, nameEn: name }).optional(),
})
export type ReviewedRow = z.infer<typeof reviewedRowSchema>

/** What a file would do, row by row. Nothing is saved by a review. */
export const importReviewSchema = z.object({
  /** What to apply the review with; missing exactly when a row was refused. */
  previewToken: z.string().min(1).nullable(),
  expiresAt: z.iso.datetime().nullable(),
  summary: z.object({ total: count, created: count, updated: count, errors: count }),
  rows: z.array(reviewedRowSchema),
})
export type ImportReview = z.infer<typeof importReviewSchema>

export const importResultSchema = z.object({ created: count, updated: count, total: count })
export type ImportResult = z.infer<typeof importResultSchema>

/** The template's column for each field the API names in a row's problem. */
const COLUMN_BY_FIELD: Record<string, string> = {
  sku: 'sku',
  barcode: 'barcode',
  nameUz: 'name_uz',
  nameRu: 'name_ru',
  nameUzc: 'name_uzc',
  nameEn: 'name_en',
  categoryId: 'category_id',
  packType: 'pack_type',
  piecesPerBox: 'pieces_per_box',
  blocksPerBox: 'blocks_per_box',
  piecesPerBlock: 'pieces_per_block',
  allowedUnits: 'allowed_units',
  'prices.retail.BOX': 'retail_box_price_uzs',
  'prices.retail.BLOCK': 'retail_block_price_uzs',
  'prices.retail.PIECE': 'retail_piece_price_uzs',
  'prices.wholesale.BOX': 'wholesale_box_price_uzs',
  'prices.wholesale.BLOCK': 'wholesale_block_price_uzs',
  'prices.wholesale.PIECE': 'wholesale_piece_price_uzs',
}

/**
 * The column of the file a problem is about, named as the file names it: that is where the
 * administrator will look. Nothing for a problem with the row as a whole. A field this screen
 * does not know is shown as the API names it, rather than hidden.
 */
export function columnOf(field: string): string | null {
  if (field === 'row') return null
  return own(COLUMN_BY_FIELD, field) ?? field
}

const PROBLEM_MESSAGES: Record<string, MessageKey> = {
  COLUMN_COUNT: 'admin.import.problem.COLUMN_COUNT',
  FORMULA: 'admin.import.problem.FORMULA',
  PACKAGING: 'admin.import.problem.PACKAGING',
  INVALID_VALUE: 'admin.import.problem.INVALID_VALUE',
  DUPLICATE_SKU: 'admin.import.problem.DUPLICATE_SKU',
  CATEGORY_NOT_FOUND: 'admin.import.problem.CATEGORY_NOT_FOUND',
  UZ_NAME_REQUIRED: 'admin.import.problem.UZ_NAME_REQUIRED',
}

/** What is wrong, in words. */
export function problemMessage(code: string): MessageKey {
  return own(PROBLEM_MESSAGES, code) ?? 'admin.import.problem.unknown'
}

/**
 * A row's problems as they are worth saying: each once, and without "the value is wrong" for a
 * cell already said to hold a formula, which is the same complaint twice.
 */
export function problemsToSay(problems: RowProblem[]): RowProblem[] {
  const formulas = new Set(
    problems.filter((problem) => problem.code === 'FORMULA').map((problem) => problem.field),
  )
  const said = new Set<string>()
  return problems.filter((problem) => {
    if (problem.code === 'INVALID_VALUE' && formulas.has(problem.field)) return false
    const key = `${problem.field}\n${problem.code}`
    if (said.has(key)) return false
    said.add(key)
    return true
  })
}
