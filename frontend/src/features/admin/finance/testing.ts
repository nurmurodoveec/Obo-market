import { NUMBER, ORDER } from '../orders/testing'

/** Sample money records for the tests of the finance screens, as the API sends them. */
export const CUSTOMER = '3d8c88ec-d781-46d5-9f2b-bf171ea1a14e'
export const OPERATION = '0f000000-0000-4000-8000-000000000001'
export const PAYMENT = '0a000000-0000-4000-8000-000000000001'
export const actor = { id: '5c0000ad-0000-4000-8000-0000000000ad', label: 'owner' }

export const payment = (patch: Record<string, unknown> = {}) => ({
  id: PAYMENT,
  operationId: OPERATION,
  orderId: ORDER,
  amountUzs: '100000',
  effectiveAmountUzs: '100000',
  method: 'CASH',
  receivedAt: '2026-12-16T09:00:00.000Z',
  recordedAt: '2026-12-16T09:05:00.000Z',
  correctionRevision: 0,
  actor,
  corrections: [],
  ...patch,
})

/** A completed customer's order of 300 000 that is not recorded as paid for yet. */
export const finance = (patch: Record<string, unknown> = {}) => ({
  orderId: ORDER,
  number: NUMBER,
  status: 'COMPLETED',
  version: 6,
  currentRevision: 1,
  totalUzs: '300000',
  customerId: CUSTOMER,
  customerVersion: 1,
  paidUzs: '0',
  remainingUzs: '300000',
  settlement: null,
  payments: [],
  ...patch,
})

export const settlement = (patch: Record<string, unknown> = {}) => ({
  id: '0b000000-0000-4000-8000-000000000001',
  mode: 'PARTIAL',
  revision: 1,
  totalUzs: '300000',
  initialPaidUzs: '100000',
  settledAt: '2026-12-16T09:05:00.000Z',
  actor,
  ...patch,
})

export const receipt = (patch: Record<string, unknown> = {}) => ({
  operationId: OPERATION,
  kind: 'SETTLEMENT',
  customerId: CUSTOMER,
  orderId: ORDER,
  paymentId: PAYMENT,
  correctionId: null,
  ...patch,
})

export const balance = (patch: Record<string, unknown> = {}) => ({
  id: CUSTOMER,
  displayName: 'Aziz Karimov',
  phone: '+998901234567',
  version: 2,
  balanceUzs: '200000',
  ...patch,
})

export const entry = (patch: Record<string, unknown> = {}) => ({
  id: '0c000000-0000-4000-8000-000000000001',
  sequence: '41',
  operationId: OPERATION,
  kind: 'CHARGE',
  amountUzs: '200000',
  balanceAfterUzs: '200000',
  createdAt: '2026-12-16T09:05:00.000Z',
  reason: null,
  actor,
  order: { id: ORDER, number: NUMBER },
  paymentId: null,
  ...patch,
})

export const account = (patch: Record<string, unknown> = {}) => ({
  customer: { id: CUSTOMER, displayName: 'Aziz Karimov', phone: '+998901234567', version: 2 },
  balanceUzs: '200000',
  openingRecorded: false,
  entries: [entry()],
  pagination: { page: 1, limit: 24, total: 1, totalPages: 1 },
  ...patch,
})

/** A correction that made a payment of 50 000 count as 45 000 by card. */
export const correction = (patch: Record<string, unknown> = {}) => ({
  id: '0a000000-0000-4000-8000-0000000000c1',
  revision: 1,
  amountUzs: '45000',
  method: 'CARD',
  receivedAt: '2026-12-16T09:00:00.000Z',
  reason: 'Kam sanalgan',
  createdAt: '2026-12-16T09:30:00.000Z',
  actor,
  ...patch,
})
