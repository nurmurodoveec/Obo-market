import { describe, expect, it } from 'vitest'
import {
  correctionOf,
  draftOf,
  gatherAll,
  isClosed,
  isCorrectable,
  isGathered,
  isPrintable,
  nextStatus,
  normalizeFilter,
  staffOrderPageSchema,
  staffOrderSchema,
} from './model'
import { line, order, summary } from './testing'

const at = (status: string, deliveryMethod = 'STORE', inventoryWorkflow = 'LEGACY') =>
  nextStatus({ status, deliveryMethod, inventoryWorkflow } as Parameters<typeof nextStatus>[0])

describe('the next status of an order', () => {
  it.each([
    ['NEW', 'CONFIRMED'],
    ['CONFIRMED', 'PREPARING'],
    ['PREPARING', 'READY'],
    ['READY', 'COMPLETED'],
    ['DELIVERING', 'COMPLETED'],
  ])('after %s comes %s', (status, next) => {
    expect(at(status)).toBe(next)
  })

  it('goes through the driver only when a driver delivers it', () => {
    expect(at('READY', 'DRIVER')).toBe('DELIVERING')
    for (const method of ['STORE', 'PARKING', 'TROLLEY'])
      expect(at('READY', method)).toBe('COMPLETED')
  })

  it.each(['COMPLETED', 'CANCELLED', 'ISSUED', 'PICKING'])('has none after %s', (status) => {
    expect(at(status)).toBeNull()
  })

  it('has none for an order kept with stock records', () => {
    expect(at('NEW', 'STORE', 'V5')).toBeNull()
  })
})

describe('what an order allows', () => {
  it.each([
    ['NEW', false, false],
    ['CONFIRMED', false, true],
    ['PREPARING', false, true],
    ['READY', false, true],
    ['DELIVERING', false, true],
    ['COMPLETED', true, true],
    ['ISSUED', true, true],
    ['CANCELLED', true, false],
  ] as const)('%s: closed %s, printable %s', (status, closed, printable) => {
    expect(isClosed({ status })).toBe(closed)
    expect(isPrintable({ status })).toBe(printable)
  })

  it('is gathered only when every line is whole and says where from', () => {
    const whole = line({ fulfilledQuantity: 2, fulfillmentSource: 'STORE' })
    const gathered = (items: unknown[]) => isGathered(staffOrderSchema.parse(order({ items })))
    expect(gathered([whole])).toBe(true)
    expect(gathered([whole, line({ position: 2 })])).toBe(false)
    expect(gathered([line({ fulfilledQuantity: 1, fulfillmentSource: 'STORE' })])).toBe(false)
    expect(gathered([line({ fulfilledQuantity: 2, fulfillmentSource: null })])).toBe(false)
  })
})

describe('what the API sends', () => {
  it('reads a page with and without what was paid', () => {
    const pagination = { page: 1, limit: 24, total: 2, totalPages: 1 }
    const items = [summary(), summary({ paidUzs: '0', remainingUzs: '300000', customer: null })]
    expect(staffOrderPageSchema.parse({ items, pagination }).items[1]?.remainingUzs).toBe('300000')
  })

  it('refuses an order without lines, or with a status it does not know', () => {
    expect(staffOrderSchema.safeParse(order()).success).toBe(true)
    expect(staffOrderSchema.safeParse(order({ items: [] })).success).toBe(false)
    expect(staffOrderSchema.safeParse(order({ status: 'LOST' })).success).toBe(false)
  })
})

describe('normalizeFilter', () => {
  it('trims the search to what the API takes and keeps the page a positive whole number', () => {
    const filter = { status: null, sort: 'created_desc', page: 1 } as const
    expect(normalizeFilter({ ...filter, query: `  ${'a'.repeat(200)}  ` }).query).toHaveLength(160)
    expect(normalizeFilter({ ...filter, query: ' Aziz ' }).query).toBe('Aziz')
    for (const page of [0, -3, Number.NaN]) {
      expect(normalizeFilter({ ...filter, query: '', page }).page).toBe(1)
    }
    expect(normalizeFilter({ ...filter, query: '', page: 2.9 }).page).toBe(2)
  })
})

describe('a correction as it is typed', () => {
  type Shown = Parameters<typeof correctionOf>[0]
  const two = (status = 'NEW') =>
    order({
      status,
      totalUzs: '340000',
      items: [
        line(),
        line({ position: 2, quantity: 2, unitPriceUzs: '20000', lineTotalUzs: '40000' }),
      ],
    }) as unknown as Shown
  const typed = (
    first: Partial<ReturnType<typeof draftOf>[number]>,
    second: Partial<ReturnType<typeof draftOf>[number]> = {},
  ) => {
    const [a, b] = draftOf(two())
    return [
      { ...a!, ...first },
      { ...b!, ...second },
    ]
  }

  it('starts as the order is', () => {
    const shown = order({
      items: [line({ fulfilledQuantity: 1, fulfillmentSource: 'BOTH' }), line({ position: 2 })],
    }) as unknown as Shown
    expect(draftOf(shown)).toEqual([
      { position: 1, quantity: '2', gathered: '1', source: 'BOTH' },
      { position: 2, quantity: '2', gathered: '0', source: '' },
    ])
    expect(correctionOf(shown, draftOf(shown))).toMatchObject({
      changed: false,
      empty: false,
      totalUzs: '600000',
    })
  })

  it('names every line with what it becomes and what the order comes to', () => {
    const result = correctionOf(two(), typed({ quantity: ' 1 ', gathered: '1', source: 'STORE' }))

    expect(result.lines).toEqual([
      { position: 1, quantity: 1, fulfilledQuantity: 1, fulfillmentSource: 'STORE' },
      { position: 2, quantity: 2, fulfilledQuantity: 0, fulfillmentSource: null },
    ])
    expect(result.totalUzs).toBe('190000')
    expect(result.changed).toBe(true)
    expect(result.problems.size).toBe(0)
  })

  it('takes out a line with none left, whatever was typed about gathering it', () => {
    const result = correctionOf(two(), typed({ quantity: '0', gathered: '2', source: 'STORE' }))

    expect(result.lines[0]).toEqual({
      position: 1,
      quantity: 0,
      fulfilledQuantity: 0,
      fulfillmentSource: null,
    })
    expect(result.totalUzs).toBe('40000')
    expect(result.problems.size).toBe(0)
    expect(result.empty).toBe(false)
  })

  it('says nothing about where from while nothing is gathered', () => {
    const result = correctionOf(two(), typed({ quantity: '3', gathered: '0', source: 'STORE' }))

    expect(result.lines[0]?.fulfillmentSource).toBeNull()
  })

  it('counts where a line was gathered from as a change', () => {
    const shown = order({
      items: [line({ fulfilledQuantity: 2, fulfillmentSource: 'STORE' })],
    }) as unknown as Shown

    expect(correctionOf(shown, draftOf(shown)).changed).toBe(false)
    expect(correctionOf(shown, [{ ...draftOf(shown)[0]!, source: 'BOTH' }]).changed).toBe(true)
    expect(correctionOf(shown, [{ ...draftOf(shown)[0]!, gathered: '1' }]).changed).toBe(true)
  })

  it.each([
    ['', 'quantity'],
    ['-1', 'quantity'],
    ['1.5', 'quantity'],
    ['01', 'quantity'],
    ['bir', 'quantity'],
    ['2147483648', 'quantity'],
  ])('refuses the quantity “%s”', (quantity, problem) => {
    expect(correctionOf(two(), typed({ quantity })).problems.get(1)).toBe(problem)
  })

  it('accepts the largest quantity the API keeps', () => {
    const result = correctionOf(two(), typed({ quantity: '2147483647' }))

    expect(result.problems.size).toBe(0)
    expect(result.totalUzs).toBe((150000n * 2147483647n + 40000n).toString())
  })

  it.each([
    [{ gathered: '3' }, 'gathered'],
    [{ gathered: '' }, 'gathered'],
    [{ gathered: 'x' }, 'gathered'],
    [{ gathered: '1' }, 'source'],
    [{ quantity: '1', gathered: '2', source: 'STORE' as const }, 'gathered'],
  ])('refuses %o as a problem with what is %s', (draft, problem) => {
    const result = correctionOf(two(), typed(draft))

    expect(result.problems.get(1)).toBe(problem)
    expect(result.problems.has(2)).toBe(false)
  })

  it.each(['READY', 'DELIVERING'])(
    'keeps every remaining line of an order that is %s fully gathered',
    (status) => {
      const full = { gathered: '2', source: 'STORE' as const }

      expect(correctionOf(two(status), typed(full, full)).problems.size).toBe(0)
      expect(
        correctionOf(two(status), typed({ ...full, gathered: '1' }, full)).problems.get(1),
      ).toBe('ungathered')
      expect(correctionOf(two(status), typed(full, { quantity: '0' })).problems.size).toBe(0)
      expect(
        correctionOf(two(status), typed({ quantity: '3', ...full }, full)).problems.get(1),
      ).toBe('ungathered')
    },
  )

  it.each(['NEW', 'CONFIRMED', 'PREPARING'])(
    'lets a line of an order that is %s be partly gathered',
    (status) => {
      expect(
        correctionOf(two(status), typed({ gathered: '1', source: 'STORE' })).problems.size,
      ).toBe(0)
    },
  )

  it('knows an order with no line left', () => {
    expect(correctionOf(two(), typed({ quantity: '0' }, { quantity: '0' }))).toMatchObject({
      empty: true,
      changed: true,
      totalUzs: '0',
    })
    expect(correctionOf(two(), typed({ quantity: '0' }, { quantity: 'x' })).empty).toBe(false)
  })

  it('marks every line that stays as gathered from one place', () => {
    const all = gatherAll(typed({ quantity: '5' }, { quantity: '0', source: 'BOTH' }), 'WAREHOUSE')

    expect(all).toEqual([
      { position: 1, quantity: '5', gathered: '5', source: 'WAREHOUSE' },
      { position: 2, quantity: '0', gathered: '0', source: 'BOTH' },
    ])
    expect(gatherAll(typed({ quantity: 'x' }), 'STORE')[0]).toMatchObject({ gathered: '0' })
  })

  it.each([
    ['NEW', 'LEGACY', true],
    ['DELIVERING', 'LEGACY', true],
    ['COMPLETED', 'LEGACY', false],
    ['CANCELLED', 'LEGACY', false],
    ['NEW', 'V5', false],
  ])('an order that is %s (%s) can be corrected: %s', (status, inventoryWorkflow, can) => {
    expect(
      isCorrectable({ status, inventoryWorkflow } as Parameters<typeof isCorrectable>[0]),
    ).toBe(can)
  })

  it('reads what a correction recorded with its event', () => {
    const parsed = staffOrderSchema.parse(
      order({
        events: [
          {
            id: '0e000000-0000-4000-8000-000000000009',
            action: 'ORDER_CORRECTED',
            fromStatus: 'NEW',
            toStatus: 'NEW',
            reason: 'Kam',
            createdAt: '2026-12-15T14:20:00.000Z',
            actor: null,
            details: { beforeTotalUzs: '300000', totalUzs: '150000', fromRevision: 1 },
          },
        ],
      }),
    )

    expect(parsed.events[0]?.details).toMatchObject({ beforeTotalUzs: '300000' })
  })
})
