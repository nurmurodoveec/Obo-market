import { describe, expect, it } from 'vitest'
import { ApiError } from '@/shared/api/http'
import {
  correctionOf,
  customerPaymentsSchema,
  debtPaymentOf,
  isOutcomeUnknown,
  isSettleable,
  momentOf,
  movementOf,
  orderFinanceResultSchema,
  pageOf,
  reasonOf,
  settlementOf,
  shopClock,
  shownTime,
  type CorrectionDraft,
  type CorrectionGround,
  type DebtPaymentDraft,
  type OrderFinance,
  type Payment,
  type SettlementDraft,
} from './model'
import { correction, finance, payment, settlement } from './testing'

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

describe('a reason', () => {
  it('is what was typed without the space around it', () => {
    expect(reasonOf('  Eski "daftar" \\ 2025 \n')).toBe('Eski "daftar" \\ 2025')
    expect(reasonOf('x')).toBe('x')
    expect(reasonOf(` ${'x'.repeat(2000)} `)).toBe('x'.repeat(2000))
  })

  it.each([
    ['nothing', ''],
    ['only space', ' \u00a0\n '],
    ['2001 characters', 'x'.repeat(2001)],
    ['two lines', 'bir\nikki'],
    ['a tab inside', 'bir\tikki'],
    ['the first control character', 'bir\u0000ikki'],
    ['the last control character', 'bir\u001fikki'],
    ['a delete character', 'bir\u007fikki'],
  ])('is not %s', (_, typed) => expect(reasonOf(typed)).toBeNull())
})

describe('a movement of a debt', () => {
  const typed = { amount: '50 000', less: false, reason: ' Eski daftar ' }

  it('raises what is owed by what was typed', () => {
    expect(movementOf(typed, '200000')).toEqual({
      amountUzs: '50000',
      reason: 'Eski daftar',
      afterUzs: '250000',
    })
  })

  it('lowers it, down to nothing', () => {
    expect(movementOf({ ...typed, amount: '200000', less: true }, '200000')).toEqual({
      amountUzs: '-200000',
      reason: 'Eski daftar',
      afterUzs: '0',
    })
    expect(movementOf({ ...typed, amount: '200001', less: true }, '200000')).toEqual({
      problem: 'below',
    })
  })

  it('does not raise it past what the API keeps', () => {
    expect(movementOf({ ...typed, amount: '7' }, '9223372036854775800')).toMatchObject({
      afterUzs: '9223372036854775807',
    })
    expect(movementOf({ ...typed, amount: '8' }, '9223372036854775800')).toEqual({
      problem: 'overflow',
    })
  })

  it.each(['', '0', '-5', '1.5', 'abc', '05', '9223372036854775808', '1'.repeat(20)])(
    'takes no amount typed as %j',
    (amount) => expect(movementOf({ ...typed, amount }, '0')).toEqual({ problem: 'amount' }),
  )

  it('needs a reason, and says what is wrong with the amount first', () => {
    expect(movementOf({ ...typed, reason: ' ' }, '0')).toEqual({ problem: 'reason' })
    expect(movementOf({ amount: '', less: false, reason: '' }, '0')).toEqual({ problem: 'amount' })
    expect(movementOf({ amount: '5', less: true, reason: '' }, '0')).toEqual({ problem: 'below' })
  })
})

describe('a payment of a debt', () => {
  const typed = (patch: Partial<DebtPaymentDraft> = {}): DebtPaymentDraft => ({
    amount: '150 000',
    method: 'CARD',
    receivedAt: '2026-12-16T14:05',
    reason: '',
    orderId: '',
    ...patch,
  })
  const ORDER_ID = '0d000000-0000-4000-8000-000000000001'

  it('is what was typed, with no reason and no order unless given', () => {
    expect(debtPaymentOf(typed(), '200000', null, NOW)).toEqual({
      payment: { amountUzs: '150000', method: 'CARD', receivedAt: '2026-12-16T09:05:00.000Z' },
      afterUzs: '50000',
    })
    const whole = debtPaymentOf(
      typed({ amount: '200000', reason: ' Bank orqali ', orderId: ORDER_ID }),
      '200000',
      '200000',
      NOW,
    )
    expect(whole).toEqual({
      payment: {
        amountUzs: '200000',
        method: 'CARD',
        receivedAt: '2026-12-16T09:05:00.000Z',
        reason: 'Bank orqali',
        orderId: ORDER_ID,
      },
      afterUzs: '0',
    })
  })

  it('is no more than the customer owes', () => {
    expect(debtPaymentOf(typed({ amount: '200001' }), '200000', null, NOW)).toEqual({
      problem: 'below',
    })
  })

  it('is no more than is unpaid of the order it counts towards', () => {
    const forOrder = typed({ orderId: ORDER_ID })
    expect(debtPaymentOf(forOrder, '200000', '149999', NOW)).toEqual({ problem: 'order' })
    expect(debtPaymentOf(forOrder, '200000', '150000', NOW)).toMatchObject({ afterUzs: '50000' })
    // Without an order, what is unpaid of one does not matter.
    expect(debtPaymentOf(typed(), '200000', '1', NOW)).toMatchObject({ afterUzs: '50000' })
  })

  it('waits for what is unpaid of the order to be known', () => {
    expect(debtPaymentOf(typed({ orderId: ORDER_ID }), '200000', null, NOW)).toEqual({
      problem: 'orderUnknown',
    })
  })

  it.each([
    ['no amount', { amount: '' }, 'amount'],
    ['nothing', { amount: '0' }, 'amount'],
    ['no time', { receivedAt: '' }, 'time'],
    ['a time more than a minute from now', { receivedAt: '2026-12-16T14:07' }, 'future'],
    ['a reason of two lines', { reason: 'bir\nikki' }, 'reason'],
  ])('is not one with %s', (_, patch, problem) =>
    expect(debtPaymentOf(typed(patch), '200000', null, NOW)).toEqual({ problem }),
  )

  it('may have been received up to a minute from now', () => {
    expect(
      debtPaymentOf(typed({ receivedAt: '2026-12-16T14:06' }), '200000', null, NOW),
    ).toMatchObject({ payment: { receivedAt: '2026-12-16T09:06:00.000Z' } })
  })
})

describe('a correction of a payment', () => {
  const kept = (patch: Record<string, unknown> = {}): Payment =>
    customerPaymentsSchema.parse({
      items: [payment({ receivedAt: '2026-12-16T09:00:42.123Z', ...patch })],
      pagination: { page: 1, limit: 24, total: 1, totalPages: 1 },
    }).items[0]!
  const typed = (patch: Partial<CorrectionDraft> = {}): CorrectionDraft => ({
    amount: '100 000',
    method: 'CASH',
    receivedAt: '2026-12-16T14:00',
    reason: ' Kam sanalgan ',
    ...patch,
  })
  const ground = (patch: Partial<CorrectionGround> = {}): CorrectionGround => ({
    guest: false,
    balanceUzs: '200000',
    order: null,
    ...patch,
  })

  it('shows the time of a payment to the minute, or when it was recorded', () => {
    expect(shownTime(kept())).toBe('2026-12-16T14:00')
    expect(shownTime(kept({ receivedAt: null }))).toBe('2026-12-16T14:05')
  })

  it('to less has the customer owe the difference more', () => {
    expect(correctionOf(kept(), typed({ amount: '90 000' }), ground(), NOW)).toEqual({
      correction: {
        amountUzs: '90000',
        method: 'CASH',
        // Left as shown, the time stays the payment's own to the millisecond.
        receivedAt: '2026-12-16T09:00:42.123Z',
        reason: 'Kam sanalgan',
      },
      movementUzs: '10000',
      afterUzs: '210000',
    })
  })

  it('to more has them owe less, down to nothing, and may be of everything', () => {
    expect(correctionOf(kept(), typed({ amount: '300000' }), ground(), NOW)).toMatchObject({
      movementUzs: '-200000',
      afterUzs: '0',
    })
    expect(correctionOf(kept(), typed({ amount: '300001' }), ground(), NOW)).toEqual({
      problem: 'below',
    })
    expect(correctionOf(kept(), typed({ amount: '0' }), ground(), NOW)).toMatchObject({
      correction: { amountUzs: '0' },
      movementUzs: '100000',
      afterUzs: '300000',
    })
    // Nothing is nothing with spaces about it too, as any other amount is.
    expect(correctionOf(kept(), typed({ amount: ' 0 ' }), ground(), NOW)).toMatchObject({
      correction: { amountUzs: '0' },
    })
  })

  it('counts from what the payment counts as now, not from how it was written', () => {
    const corrected = kept({ effectiveAmountUzs: '45000', method: 'CARD', correctionRevision: 1 })
    expect(
      correctionOf(corrected, typed({ amount: '40000', method: 'CARD' }), ground(), NOW),
    ).toMatchObject({ movementUzs: '5000', afterUzs: '205000' })
    expect(
      correctionOf(corrected, typed({ amount: '45000', method: 'CARD' }), ground(), NOW),
    ).toEqual({ problem: 'unchanged' })
  })

  it('of the method or the time alone moves no debt', () => {
    expect(correctionOf(kept(), typed({ method: 'TRANSFER' }), ground(), NOW)).toMatchObject({
      correction: { method: 'TRANSFER', receivedAt: '2026-12-16T09:00:42.123Z' },
      movementUzs: '0',
      afterUzs: '200000',
    })
    expect(
      correctionOf(kept(), typed({ receivedAt: '2026-12-16T13:59' }), ground(), NOW),
    ).toMatchObject({ correction: { receivedAt: '2026-12-16T08:59:00.000Z' }, movementUzs: '0' })
  })

  it('that changes nothing is none', () => {
    expect(correctionOf(kept(), typed(), ground(), NOW)).toEqual({ problem: 'unchanged' })
    // Typed anew as the very same moment, it is still the same.
    const onTheMinute = kept({ receivedAt: '2026-12-16T09:00:00.000Z' })
    expect(correctionOf(onTheMinute, typed(), ground(), NOW)).toEqual({ problem: 'unchanged' })
  })

  it('gives a payment kept without its time one', () => {
    expect(
      correctionOf(
        kept({ receivedAt: null }),
        typed({ receivedAt: '2026-12-16T14:05' }),
        ground(),
        NOW,
      ),
    ).toMatchObject({
      correction: { receivedAt: '2026-12-16T09:05:00.000Z' },
      movementUzs: '0',
    })
  })

  it('does not take a new time that is none or is yet to come', () => {
    expect(correctionOf(kept(), typed({ receivedAt: '' }), ground(), NOW)).toEqual({
      problem: 'time',
    })
    expect(correctionOf(kept(), typed({ receivedAt: '2026-12-16T14:07' }), ground(), NOW)).toEqual({
      problem: 'future',
    })
  })

  it('keeps the amount of a guest payment', () => {
    const guest = ground({ guest: true, balanceUzs: null })
    expect(correctionOf(kept(), typed({ amount: '99999' }), guest, NOW)).toEqual({
      problem: 'guest',
    })
    expect(correctionOf(kept(), typed({ method: 'CARD' }), guest, NOW)).toEqual({
      correction: {
        amountUzs: '100000',
        method: 'CARD',
        receivedAt: '2026-12-16T09:00:42.123Z',
        reason: 'Kam sanalgan',
      },
      movementUzs: '0',
      afterUzs: null,
    })
  })

  it('does not pay for an order more than it costs', () => {
    const order = { totalUzs: '300000', paidUzs: '250000' }
    const onOrder = ground({ balanceUzs: null, order })
    expect(correctionOf(kept(), typed({ amount: '150001' }), onOrder, NOW)).toEqual({
      problem: 'order',
    })
    expect(correctionOf(kept(), typed({ amount: '150000' }), onOrder, NOW)).toMatchObject({
      movementUzs: '-50000',
      afterUzs: null,
    })
  })

  it('does not raise the debt past what the API keeps', () => {
    const most = ground({ balanceUzs: '9223372036854775800' })
    expect(correctionOf(kept(), typed({ amount: '99993' }), most, NOW)).toMatchObject({
      afterUzs: '9223372036854775807',
    })
    expect(correctionOf(kept(), typed({ amount: '99992' }), most, NOW)).toEqual({
      problem: 'overflow',
    })
  })

  it.each(['', '-1', '00', '1.5', 'x', '9223372036854775808'])(
    'takes no amount typed as %j',
    (amount) =>
      expect(correctionOf(kept(), typed({ amount }), ground(), NOW)).toEqual({ problem: 'amount' }),
  )

  it('needs a reason', () => {
    expect(correctionOf(kept(), typed({ amount: '1', reason: ' ' }), ground(), NOW)).toEqual({
      problem: 'reason',
    })
  })

  it('reads every correction of a payment with what it says', () => {
    const read = kept({ correctionRevision: 1, corrections: [correction()] })
    expect(read.corrections).toEqual([correction()])
    expect(() => kept({ corrections: [{ id: correction().id }] })).toThrow()
  })
})
