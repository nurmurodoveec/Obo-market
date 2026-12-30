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

const correctionSchema = z.object({
  id: z.uuid(),
  revision: z.number().int().positive(),
  amountUzs: amountSchema,
  method: z.enum(PAYMENT_METHODS),
  receivedAt: z.iso.datetime(),
  reason: z.string(),
  createdAt: z.iso.datetime(),
  actor: actorSchema,
})

const paymentSchema = z.object({
  id: z.uuid(),
  operationId: z.uuid(),
  orderId: z.uuid().nullable(),
  /** As first written; a correction never changes it. */
  amountUzs: uzsSchema,
  /** What the payment counts as after its newest correction. */
  effectiveAmountUzs: amountSchema,
  /** How and when it came, as its newest correction says. */
  method: z.enum(PAYMENT_METHODS),
  receivedAt: z.iso.datetime().nullable(),
  recordedAt: z.iso.datetime(),
  correctionRevision: z.number().int().nonnegative(),
  actor: actorSchema,
  /** Newest first. */
  corrections: z.array(correctionSchema),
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
    const typed = typedUzs(draft.paid)
    if (typed === null || typed >= total) return { problem: 'amount' }
    paid = typed
  }
  const received = receivedOf(draft.receivedAt, now)
  if (received.problem) return received
  return {
    settlement: { mode, paidUzs: paid.toString(), method: draft.method, receivedAt: received.at },
    owedUzs: (total - paid).toString(),
  }
}

/** An amount above nothing as typed, spaces allowed, or null when it is not one the API takes. */
function typedUzs(typed: string): bigint | null {
  const digits = typed.replace(/\s/g, '')
  if (!/^[1-9][0-9]{0,18}$/.test(digits)) return null
  const amount = BigInt(digits)
  return amount > MAX_UZS ? null : amount
}

/** The moment money is said to have been received at, no later than the API takes. */
function receivedOf(
  local: string,
  now: Date,
): { at: string; problem?: undefined } | { problem: 'time' | 'future' } {
  const at = momentOf(local)
  if (!at) return { problem: 'time' }
  if (new Date(at).getTime() > now.getTime() + CLOCK_ALLOWANCE_MS) return { problem: 'future' }
  return { at }
}

/** The API takes a reason of up to 2000 characters. */
export const MAX_REASON = 2000

/** A reason as the API takes it: the space around it gone, or null when it is not one. */
export function reasonOf(typed: string): string | null {
  const reason = typed.trim()
  const fits = reason.length >= 1 && reason.length <= MAX_REASON
  const plain = [...reason].every((sign) => sign.charCodeAt(0) >= 0x20 && sign !== '\u007f')
  return fits && plain ? reason : null
}

export type FinanceProblem =
  | 'amount'
  | 'reason'
  | 'time'
  | 'future'
  /** The customer would owe less than nothing. */
  | 'below'
  | 'overflow'
  /** More than is unpaid of the order, or the order would be paid for more than it costs. */
  | 'order'
  /** What is unpaid of the order chosen has not been read yet. */
  | 'orderUnknown'
  | 'guest'
  | 'unchanged'
type Refused = { problem: FinanceProblem }

/** A debt from before these records, or an adjustment, as typed. */
export interface MovementDraft {
  amount: string
  /** The customer is to owe less: only an adjustment can. */
  less: boolean
  reason: string
}
export type MovementCheck =
  { amountUzs: string; reason: string; afterUzs: string; problem?: undefined } | Refused

/** Checks a movement against what the customer owes now. */
export function movementOf(draft: MovementDraft, balanceUzs: string): MovementCheck {
  const typed = typedUzs(draft.amount)
  if (typed === null) return { problem: 'amount' }
  const amount = draft.less ? -typed : typed
  const after = BigInt(balanceUzs) + amount
  if (after < 0n) return { problem: 'below' }
  if (after > MAX_UZS) return { problem: 'overflow' }
  const reason = reasonOf(draft.reason)
  if (!reason) return { problem: 'reason' }
  return { amountUzs: amount.toString(), reason, afterUzs: after.toString() }
}

/** A payment of a debt, as typed. */
export interface DebtPaymentDraft {
  amount: string
  method: PaymentMethod
  receivedAt: string
  /** May be left empty. */
  reason: string
  /** The order the payment counts towards, or empty for none. */
  orderId: string
}
export interface DebtPayment {
  amountUzs: string
  method: PaymentMethod
  receivedAt: string
  reason?: string
  orderId?: string
}
export type DebtPaymentCheck =
  { payment: DebtPayment; afterUzs: string; problem?: undefined } | Refused

/**
 * Checks a payment of a debt against what the customer owes now.
 *
 * @param orderLeftUzs what is unpaid of the order chosen; null while that is not known
 */
export function debtPaymentOf(
  draft: DebtPaymentDraft,
  balanceUzs: string,
  orderLeftUzs: string | null,
  now: Date,
): DebtPaymentCheck {
  const amount = typedUzs(draft.amount)
  if (amount === null) return { problem: 'amount' }
  const after = BigInt(balanceUzs) - amount
  if (after < 0n) return { problem: 'below' }
  if (draft.orderId) {
    if (orderLeftUzs === null) return { problem: 'orderUnknown' }
    if (amount > BigInt(orderLeftUzs)) return { problem: 'order' }
  }
  const received = receivedOf(draft.receivedAt, now)
  if (received.problem) return received
  const payment: DebtPayment = {
    amountUzs: amount.toString(),
    method: draft.method,
    receivedAt: received.at,
  }
  if (draft.reason.trim()) {
    const reason = reasonOf(draft.reason)
    if (!reason) return { problem: 'reason' }
    payment.reason = reason
  }
  if (draft.orderId) payment.orderId = draft.orderId
  return { payment, afterUzs: after.toString() }
}

/** What a payment really was, as typed. */
export interface CorrectionDraft {
  amount: string
  method: PaymentMethod
  receivedAt: string
  reason: string
}
export interface Correction {
  amountUzs: string
  method: PaymentMethod
  receivedAt: string
  reason: string
}
/** What a correction is checked against, as far as the screen it is made on knows. */
export interface CorrectionGround {
  /** A guest's payment, which keeps its amount. */
  guest: boolean
  /** What the customer owes now; null where that is not shown. */
  balanceUzs: string | null
  /** The order the payment is for; null where its figures are not shown. */
  order: Pick<OrderFinance, 'totalUzs' | 'paidUzs'> | null
}
export type CorrectionCheck =
  | {
      correction: Correction
      /** By how much the customer's debt moves: above nothing when they owe more. */
      movementUzs: string
      afterUzs: string | null
      problem?: undefined
    }
  | Refused

/** The time of a payment as the correction form first shows it. */
export const shownTime = (payment: Pick<Payment, 'receivedAt' | 'recordedAt'>): string =>
  shopClock(new Date(payment.receivedAt ?? payment.recordedAt))

/**
 * Checks a correction against the payment as it counts now. A time left as the form showed it
 * stays the payment's own, to the millisecond: the form shows minutes only.
 */
export function correctionOf(
  payment: Payment,
  draft: CorrectionDraft,
  ground: CorrectionGround,
  now: Date,
): CorrectionCheck {
  const digits = draft.amount.replace(/\s/g, '')
  const amount = digits === '0' ? 0n : typedUzs(digits)
  if (amount === null) return { problem: 'amount' }
  let receivedAt = payment.receivedAt
  if (receivedAt === null || draft.receivedAt !== shownTime(payment)) {
    const received = receivedOf(draft.receivedAt, now)
    if (received.problem) return received
    receivedAt = received.at
  }
  const movement = BigInt(payment.effectiveAmountUzs) - amount
  if (ground.guest && movement !== 0n) return { problem: 'guest' }
  const sameTime =
    payment.receivedAt !== null &&
    new Date(payment.receivedAt).getTime() === new Date(receivedAt).getTime()
  if (movement === 0n && draft.method === payment.method && sameTime) {
    return { problem: 'unchanged' }
  }
  if (ground.order && BigInt(ground.order.paidUzs) - movement > BigInt(ground.order.totalUzs)) {
    return { problem: 'order' }
  }
  let after: bigint | null = null
  if (ground.balanceUzs !== null) {
    after = BigInt(ground.balanceUzs) + movement
    if (after < 0n) return { problem: 'below' }
    if (after > MAX_UZS) return { problem: 'overflow' }
  }
  const reason = reasonOf(draft.reason)
  if (!reason) return { problem: 'reason' }
  return {
    correction: { amountUzs: amount.toString(), method: draft.method, receivedAt, reason },
    movementUzs: movement.toString(),
    afterUzs: after === null ? null : after.toString(),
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
