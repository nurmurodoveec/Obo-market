import { describe, expect, it } from 'vitest'
import { ApiError } from '@/shared/api/http'
import {
  isOutcomeUnknown,
  isSettleable,
  momentOf,
  orderFinanceResultSchema,
  pageOf,
  settlementOf,
  shopClock,
  type OrderFinance,
  type SettlementDraft,
} from './model'
import { finance, payment, settlement } from './testing'

const NOW = new Date('2026-12-16T09:05:30.000Z')
const order = { totalUzs: '300000' }
const draft = (patch: Partial<SettlementDraft> = {}): SettlementDraft => ({
  mode: 'FULL',
  paid: '',
  method: 'CASH',
  receivedAt: '2026-12-16T14:05',
  ...patch,
})
const parsed = (patch: Record<string, unknown> = {}): OrderFinance =>
  orderFinanceResultSchema.parse({ item: finance(patch) }).item

describe('the shop clock', () => {
  it('shows a moment as Tashkent has it, to the minute', () => {
    expect(shopClock(NOW)).toBe('2026-12-16T14:05')
    expect(shopClock(new Date('2026-12-31T19:00:00.000Z'))).toBe('2027-01-01T00:00')
    expect(shopClock(new Date('2026-12-31T18:59:59.999Z'))).toBe('2026-12-31T23:59')
  })

  it('reads a time typed on it as the moment it names', () => {
    expect(momentOf('2026-12-16T14:05')).toBe('2026-12-16T09:05:00.000Z')
    expect(momentOf('2027-01-01T00:00')).toBe('2026-12-31T19:00:00.000Z')
  })

  it.each([
    '',
    '2026-12-16',
    '14:05',
    '2026-12-16T14:05:00',
    '2026-13-40T14:05',
    '2026-12-16 14:05',
    'yesterday',
  ])('reads %j as no moment', (typed) => expect(momentOf(typed)).toBeNull())
})

describe('settlementOf', () => {
  it('in full sends the order total as what was received', () => {
    expect(settlementOf(order, draft({ paid: '5', method: 'CARD' }), NOW)).toEqual({
      settlement: {
        mode: 'FULL',
        paidUzs: '300000',
        method: 'CARD',
        receivedAt: '2026-12-16T09:05:00.000Z',
      },
      owedUzs: '0',
    })
  })

  it('in part sends what was typed and owes the rest', () => {
    expect(settlementOf(order, draft({ mode: 'PARTIAL', paid: ' 100 000 ' }), NOW)).toEqual({
      settlement: {
        mode: 'PARTIAL',
        paidUzs: '100000',
        method: 'CASH',
        receivedAt: '2026-12-16T09:05:00.000Z',
      },
      owedUzs: '200000',
    })
    expect(settlementOf(order, draft({ mode: 'PARTIAL', paid: '299999' }), NOW)).toMatchObject({
      owedUzs: '1',
    })
    expect(settlementOf(order, draft({ mode: 'PARTIAL', paid: '1' }), NOW)).toMatchObject({
      owedUzs: '299999',
    })
  })

  it.each(['', '0', 'abc', '-5', '1.5', '1e3', '0100', '300000', '300001', '9'.repeat(20)])(
    'in part refuses %j as the amount',
    (paid) =>
      expect(settlementOf(order, draft({ mode: 'PARTIAL', paid }), NOW)).toEqual({
        problem: 'amount',
      }),
  )

  it('refuses a part payment above what can be kept, however large the order', () => {
    const largest = { totalUzs: '9223372036854775807' }
    const typed = (paid: string) => settlementOf(largest, draft({ mode: 'PARTIAL', paid }), NOW)
    expect(typed('9223372036854775806')).toMatchObject({ owedUzs: '1' })
    expect(typed('9223372036854775807')).toEqual({ problem: 'amount' })
    expect(typed('9223372036854775808')).toEqual({ problem: 'amount' })
  })

  it('on credit sends nothing received, no method and no time, whatever was typed', () => {
    expect(
      settlementOf(order, draft({ mode: 'CREDIT', paid: '7', receivedAt: 'never' }), NOW),
    ).toEqual({
      settlement: { mode: 'CREDIT', paidUzs: '0', method: null, receivedAt: null },
      owedUzs: '300000',
    })
  })

  it.each(['PARTIAL', 'CREDIT'] as const)('for a guest is in full, though %s was chosen', (mode) =>
    expect(settlementOf(order, draft({ mode, paid: '5' }), NOW, true)).toMatchObject({
      settlement: { mode: 'FULL', paidUzs: '300000', method: 'CASH' },
      owedUzs: '0',
    }),
  )

  it('needs the time the money was received', () => {
    expect(settlementOf(order, draft({ receivedAt: '' }), NOW)).toEqual({ problem: 'time' })
    expect(
      settlementOf(order, draft({ mode: 'PARTIAL', paid: '5', receivedAt: 'x' }), NOW),
    ).toEqual({ problem: 'time' })
    // What is wrong with the amount is said first.
    expect(settlementOf(order, draft({ mode: 'PARTIAL', paid: '', receivedAt: '' }), NOW)).toEqual({
      problem: 'amount',
    })
  })

  it('takes money received up to a minute from now and no later', () => {
    const at = (receivedAt: string) => settlementOf(order, draft({ receivedAt }), NOW)
    // Now is 14:05:30 on the shop clock.
    expect(at('2026-12-16T14:06')).toMatchObject({ owedUzs: '0' })
    expect(at('2026-12-16T14:07')).toEqual({ problem: 'future' })
    expect(
      settlementOf(
        order,
        draft({ receivedAt: '2026-12-16T14:06' }),
        new Date(NOW.getTime() - 30_001),
      ),
    ).toEqual({ problem: 'future' })
    expect(
      settlementOf(
        order,
        draft({ receivedAt: '2026-12-16T14:06' }),
        new Date(NOW.getTime() - 30_000),
      ),
    ).toMatchObject({ owedUzs: '0' })
    expect(at('2020-01-01T00:00')).toMatchObject({ owedUzs: '0' })
  })
})

describe('isSettleable', () => {
  it('is a completed order with nothing recorded for it', () => {
    expect(isSettleable(parsed())).toBe(true)
  })

  it.each([
    ['is not completed', { status: 'DELIVERING' }],
    ['is cancelled', { status: 'CANCELLED' }],
    ['is recorded already', { settlement: settlement() }],
    ['has payments kept from before', { payments: [payment()] }],
  ])('is not an order that %s', (_, patch) => expect(isSettleable(parsed(patch))).toBe(false))
})

describe('what a failure means', () => {
  it.each([
    [new TypeError('Failed to fetch'), true],
    [new ApiError(500, 'INTERNAL_ERROR'), true],
    [new ApiError(502, 'REQUEST_FAILED'), true],
    [new ApiError(409, 'FINANCE_BUSY'), true],
    [new ApiError(200, 'INVALID_RESPONSE'), true],
    [new ApiError(409, 'ORDER_STALE'), false],
    [new ApiError(400, 'INVALID_REQUEST'), false],
    [new ApiError(499, 'REQUEST_FAILED'), false],
  ])('%s leaves the outcome unknown: %s', (error, unknown) =>
    expect(isOutcomeUnknown(error)).toBe(unknown),
  )
})

describe('pageOf', () => {
  it.each([
    ['3', 3],
    ['1', 1],
    [null, 1],
    ['', 1],
    ['0', 1],
    ['-2', 1],
    ['1.5', 1],
    ['x', 1],
  ])('reads %j as page %i', (value, page) => expect(pageOf(value)).toBe(page))
})
