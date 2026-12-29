import { z } from 'zod'
import { ApiError } from '@/shared/api/http'
import { MAX_UZS } from '@/shared/lib/money'

/** Contract: api/openapi/payment.yaml, money received for orders and owed by customers. */
const uzsSchema = z.string().regex(/^[1-9][0-9]{0,18}$/)
const amountSchema = z.string().regex(/^(0|[1-9][0-9]{0,18})$/)
const signedSchema = z.string().regex(/^-?[1-9][0-9]{0,18}$/)
const version = z.number().int().positive()

export const SETTLEMENT_MODES = ['FULL', 'PARTIAL', 'CREDIT'] as const
export type SettlementMode = (typeof SETTLEMENT_MODES)[number]
export const PAYMENT_METHODS = ['CASH', 'CARD', 'TRANSFER'] as const
export type PaymentMethod = (typeof PAYMENT_METHODS)[number]

const actorSchema = z.object({ id: z.uuid(), label: z.string() })
const paginationSchema = z.object({
  page: z.number().int().positive(),
  limit: z.number().int().positive(),
  total: z.number().int().nonnegative(),
  totalPages: z.number().int().nonnegative(),
})

const paymentSchema = z.object({
  id: z.uuid(),
  operationId: z.uuid(),
  orderId: z.uuid().nullable(),
  amountUzs: uzsSchema,
  /** What the payment counts as after its newest correction. */
  effectiveAmountUzs: amountSchema,
  method: z.enum(PAYMENT_METHODS),
  receivedAt: z.iso.datetime().nullable(),
  recordedAt: z.iso.datetime(),
  correctionRevision: z.number().int().nonnegative(),
  actor: actorSchema,
  corrections: z.array(z.object({ id: z.uuid() }).loose()),
})
export type Payment = z.infer<typeof paymentSchema>

const orderFinanceSchema = z.object({
  orderId: z.uuid(),
  number: z.string(),
  status: z.string(),
  /** Sent back with a settlement: the API refuses one decided on an older order. */
  version,
  currentRevision: version,
  totalUzs: uzsSchema,
  /** null for a guest's order, which can only be paid in full. */
  customerId: z.uuid().nullable(),
  customerVersion: version.nullable(),
  paidUzs: amountSchema,
  remainingUzs: amountSchema,
  settlement: z
    .object({
      id: z.uuid(),
      mode: z.enum(SETTLEMENT_MODES),
      revision: version,
      totalUzs: uzsSchema,
      initialPaidUzs: amountSchema,
      settledAt: z.iso.datetime(),
      actor: actorSchema,
    })
    .nullable(),
  payments: z.array(paymentSchema),
})
export type OrderFinance = z.infer<typeof orderFinanceSchema>
export const orderFinanceResultSchema = z.object({ item: orderFinanceSchema })

export const receiptSchema = z.object({
  operationId: z.uuid(),
  kind: z.string(),
  customerId: z.uuid().nullable(),
  orderId: z.uuid().nullable(),
  paymentId: z.uuid().nullable(),
  correctionId: z.uuid().nullable(),
})
export type Receipt = z.infer<typeof receiptSchema>

const customerSchema = z.object({
  id: z.uuid(),
  displayName: z.string(),
  phone: z.string().nullable(),
  version,
})

export const customerBalancesSchema = z.object({
  items: z.array(customerSchema.extend({ balanceUzs: amountSchema })),
  pagination: paginationSchema,
})
export type CustomerBalances = z.infer<typeof customerBalancesSchema>
export type CustomerBalance = CustomerBalances['items'][number]

export const LEDGER_KINDS = ['OPENING', 'CHARGE', 'PAYMENT', 'ADJUSTMENT'] as const

const entrySchema = z.object({
  id: z.uuid(),
  sequence: z.string(),
  operationId: z.uuid(),
  kind: z.enum(LEDGER_KINDS),
  /** Above nothing when the customer owes more. */
  amountUzs: signedSchema,
  balanceAfterUzs: amountSchema,
  createdAt: z.iso.datetime(),
  reason: z.string().nullable(),
  actor: actorSchema,
  order: z.object({ id: z.uuid(), number: z.string() }).nullable(),
  paymentId: z.uuid().nullable(),
})
export type LedgerEntry = z.infer<typeof entrySchema>

export const customerAccountSchema = z.object({
  customer: customerSchema,
  balanceUzs: amountSchema,
  openingRecorded: z.boolean(),
  entries: z.array(entrySchema),
  pagination: paginationSchema,
})
export type CustomerAccount = z.infer<typeof customerAccountSchema>

export const customerPaymentsSchema = z.object({
  items: z.array(paymentSchema),
  pagination: paginationSchema,
})
export type CustomerPayments = z.infer<typeof customerPaymentsSchema>

export const PAGE_SIZE = 24
/** The API takes a search of up to 160 characters. */
export const MAX_SEARCH = 160

/** A page number as the address bar gives it: anything that is not one means the first page. */
export const pageOf = (value: unknown): number => {
  const page = Number(value)
  return Number.isSafeInteger(page) && page >= 1 ? page : 1
}

/** What the settlement form holds, as typed. */
export interface SettlementDraft {
  mode: SettlementMode
  /** Digits, spaces allowed; only looked at for a part payment. */
  paid: string
  method: PaymentMethod
  /** A `datetime-local` value on the shop's clock: `2026-12-29T14:05`. */
  receivedAt: string
}

export type SettlementProblem = 'amount' | 'time' | 'future'

/** What is sent to record an order as paid for; `paidUzs` is what was actually received. */
export interface Settlement {
  mode: SettlementMode
  paidUzs: string
  method: PaymentMethod | null
  receivedAt: string | null
}

/** A draft of one order's settlement, checked: what to send, or what is wrong with it. */
export type SettlementCheck =
  { settlement: Settlement; owedUzs: string; problem?: undefined } | { problem: SettlementProblem }

const SHOP_OFFSET = '+05:00'
const LOCAL_MINUTE = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/
/** The API takes money received up to a minute from its own now. */
const CLOCK_ALLOWANCE_MS = 60_000

/** A moment as a `datetime-local` field shows it on the shop's clock (Tashkent, UTC+5). */
export function shopClock(moment: Date): string {
  return new Date(moment.getTime() + 5 * 3_600_000).toISOString().slice(0, 16)
}

/** The moment a `datetime-local` value on the shop's clock names, or null when it names none. */
export function momentOf(local: string): string | null {
  if (!LOCAL_MINUTE.test(local)) return null
  const moment = new Date(`${local}:00${SHOP_OFFSET}`)
  return Number.isNaN(moment.getTime()) ? null : moment.toISOString()
}

/**
 * Checks a draft against the order it is for.
 *
 * @param guest a guest's order, which has nobody to owe the rest and so is paid in full
 */
export function settlementOf(
  order: Pick<OrderFinance, 'totalUzs'>,
  draft: SettlementDraft,
  now: Date,
  guest = false,
): SettlementCheck {
  const total = BigInt(order.totalUzs)
  const mode = guest ? 'FULL' : draft.mode
  if (mode === 'CREDIT') {
    return {
      settlement: { mode, paidUzs: '0', method: null, receivedAt: null },
      owedUzs: total.toString(),
    }
  }
  let paid = total
  if (mode === 'PARTIAL') {
    const typed = draft.paid.replace(/\s/g, '')
    if (!/^[1-9][0-9]{0,18}$/.test(typed)) return { problem: 'amount' }
    paid = BigInt(typed)
    if (paid > MAX_UZS || paid >= total) return { problem: 'amount' }
  }
  const receivedAt = momentOf(draft.receivedAt)
  if (!receivedAt) return { problem: 'time' }
  if (new Date(receivedAt).getTime() > now.getTime() + CLOCK_ALLOWANCE_MS) {
    return { problem: 'future' }
  }
  return {
    settlement: { mode, paidUzs: paid.toString(), method: draft.method, receivedAt },
    owedUzs: (total - paid).toString(),
  }
}

/**
 * Whether an order can be recorded as paid for now: completed, not recorded yet, and with no
 * payments kept from before these records, which the API wants reviewed first.
 */
export function isSettleable(finance: OrderFinance): boolean {
  return finance.status === 'COMPLETED' && !finance.settlement && finance.payments.length === 0
}

/**
 * Whether a failed recording may in fact have been made: the request left and no answer came, or
 * the API could not say. A refusal the API gave is certain: nothing was recorded.
 */
export function isOutcomeUnknown(error: unknown): boolean {
  return (
    !(error instanceof ApiError) ||
    error.status >= 500 ||
    // Busy, the API may yet have made it; an answer that cannot be read was an answer to something.
    error.code === 'FINANCE_BUSY' ||
    error.code === 'INVALID_RESPONSE'
  )
}
