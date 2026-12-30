import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Outlet } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { NUMBER, ORDER } from '../../orders/testing'
import { administrator, api, CSRF, failure, sessionOf, show } from '../../testing/workspace'
import type { Call } from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import {
  account,
  correction,
  CUSTOMER,
  entry,
  finance,
  OPERATION,
  payment,
  PAYMENT,
  receipt,
} from '../testing'
import { CustomerAccountPage } from './CustomerAccountPage'

const ACCOUNT = `GET /api/admin/finance/customers/${CUSTOMER}`
const PAYMENTS = `${ACCOUNT}/payments`
const OPENING = `POST /api/admin/finance/customers/${CUSTOMER}/opening`
const ADJUST = `POST /api/admin/finance/customers/${CUSTOMER}/adjustments`
const PAY = `POST /api/admin/finance/customers/${CUSTOMER}/payments`
const CORRECT = `POST /api/admin/finance/payments/${PAYMENT}/corrections`
const ORDER_MONEY = `GET /api/admin/finance/orders/${ORDER}`
const LOOKUP = `GET /api/admin/finance/operations/${OPERATION}`
const SECOND = '0f000000-0000-4000-8000-000000000002'
const paid = (items: unknown[] = []) => ({
  items,
  pagination: { page: 1, limit: 24, total: items.length, totalPages: 1 },
})
const done = (kind: string) => [200, receipt({ kind, orderId: null, paymentId: null })] as const

function open() {
  const workspace: Workspace = { session: sessionOf(administrator) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { path: 'finance', element: <p>the list</p> },
          { path: 'finance/:customerId', element: <CustomerAccountPage /> },
          { path: 'orders/:id', element: <p>the order</p> },
        ],
      },
    ],
    `/admin/finance/${CUSTOMER}`,
  )
}
const sent = (calls: Call[]) => calls.filter((call) => call.method === 'POST')
const reads = (calls: Call[], path: string) =>
  calls.filter((call) => call.method === 'GET' && call.path.startsWith(path)).length
const actions = () =>
  within(screen.getByRole('heading', { name: 'Amallar' }).closest('section') as HTMLElement)
const start = async (name: string) => fireEvent.click(await screen.findByRole('button', { name }))
const type = (label: string, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } })
const review = () => fireEvent.click(screen.getByRole('button', { name: 'Davom etish' }))
const confirm = () => fireEvent.click(screen.getByRole('button', { name: 'Ha, yozilsin' }))
const asked = () => [...document.querySelectorAll('form dl > div')].map((row) => row.textContent)

beforeEach(() => {
  // Only the clock is held: 14:05 in Tashkent. Timers run as they do.
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-12-16T09:05:30.000Z'))
  vi.spyOn(crypto, 'randomUUID').mockReturnValueOnce(OPERATION).mockReturnValueOnce(SECOND)
})
afterEach(() => {
  vi.useRealTimers()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

describe('what can be recorded about an account', () => {
  it('is a payment, an adjustment and, until it is entered, a debt from before', async () => {
    api({ [ACCOUNT]: [200, account()], [PAYMENTS]: [200, paid()] })
    open()

    await screen.findByRole('heading', { name: 'Amallar' })
    expect(
      actions()
        .getAllByRole('button')
        .map((button) => button.textContent),
    ).toEqual(['Qarz to‘lovini qabul qilish', 'Qarzni tuzatish', 'Boshlang‘ich qarzni yozish'])
  })

  it('is no debt from before once one is entered, and no payment when nothing is owed', async () => {
    api({
      [ACCOUNT]: [200, account({ balanceUzs: '0', openingRecorded: true, entries: [] })],
      [PAYMENTS]: [200, paid()],
    })
    open()

    await screen.findByRole('heading', { name: 'Amallar' })
    expect(
      actions()
        .getAllByRole('button')
        .map((button) => button.textContent),
    ).toEqual(['Qarzni tuzatish'])
  })
})

describe('a debt from before', () => {
  it('is recorded after asking, with its reason, and the account is read again', async () => {
    const calls = api({
      [ACCOUNT]: [
        [200, account()],
        [200, account({ balanceUzs: '250000', openingRecorded: true })],
      ],
      [PAYMENTS]: [200, paid()],
      [OPENING]: done('OPENING'),
    })
    open()

    await start('Boshlang‘ich qarzni yozish')
    expect(screen.getByRole('heading', { name: 'Boshlang‘ich qarzni yozish' })).toBeInTheDocument()
    // What is owed is only raised by it: there is nothing to choose.
    expect(screen.queryByLabelText('Nima qilinadi')).toBeNull()
    type('Summa', '50 000')
    type('Sabab', '  Eski daftardan ')
    review()

    expect(
      screen.getByText('Yozuv saqlangach o‘chirilmaydi. Hammasi to‘g‘rimi?'),
    ).toBeInTheDocument()
    expect(asked()).toEqual([
      'Qarz o‘zgarishi+50 000 so‘m',
      'Qarz bo‘ladi250 000 so‘m',
      'SababEski daftardan',
    ])
    expect(sent(calls)).toEqual([])
    confirm()

    expect(await screen.findByRole('status')).toHaveTextContent('Yozildi.')
    expect(sent(calls)).toEqual([
      {
        method: 'POST',
        path: `/api/admin/finance/customers/${CUSTOMER}/opening`,
        body: {
          operationId: OPERATION,
          confirmed: true,
          expectedVersion: 2,
          amountUzs: '50000',
          reason: 'Eski daftardan',
        },
        csrf: CSRF,
      },
    ])
    await waitFor(() =>
      expect(screen.queryByRole('button', { name: 'Boshlang‘ich qarzni yozish' })).toBeNull(),
    )
    expect(screen.getByRole('button', { name: 'Qarzni tuzatish' })).toBeInTheDocument()
    expect(reads(calls, `/api/admin/finance/customers/${CUSTOMER}?`)).toBe(2)
    expect(reads(calls, `/api/admin/finance/customers/${CUSTOMER}/payments`)).toBe(2)
  })
})

describe('an adjustment', () => {
  it('lowers what is owed, sent as an amount below nothing', async () => {
    const calls = api({
      [ACCOUNT]: [200, account()],
      [PAYMENTS]: [200, paid()],
      [ADJUST]: done('ADJUSTMENT'),
    })
    open()

    await start('Qarzni tuzatish')
    expect(screen.getByRole('heading', { name: 'Qarzni tuzatish' })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Boshlang‘ich qarzni yozish' })).toBeNull()
    type('Nima qilinadi', 'LESS')
    expect(screen.getByLabelText('Nima qilinadi')).toHaveValue('LESS')
    type('Summa', '200000')
    type('Sabab', 'Kechirildi')
    review()

    expect(asked()).toEqual([
      'Qarz o‘zgarishi−200 000 so‘m',
      'Qarz bo‘ladi0 so‘m',
      'SababKechirildi',
    ])
    confirm()

    await screen.findByRole('status')
    expect(sent(calls).map((call) => [call.path, call.body])).toEqual([
      [
        `/api/admin/finance/customers/${CUSTOMER}/adjustments`,
        {
          operationId: OPERATION,
          confirmed: true,
          expectedVersion: 2,
          amountUzs: '-200000',
          reason: 'Kechirildi',
        },
      ],
    ])
  })

  it('raises it unless told otherwise', async () => {
    const calls = api({
      [ACCOUNT]: [200, account()],
      [PAYMENTS]: [200, paid()],
      [ADJUST]: done('ADJUSTMENT'),
    })
    open()

    await start('Qarzni tuzatish')
    expect(screen.getByLabelText('Nima qilinadi')).toHaveValue('MORE')
    type('Summa', '1 000')
    type('Sabab', 'Yetkazish haqi')
    review()
    expect(asked()[0]).toBe('Qarz o‘zgarishi+1 000 so‘m')
    confirm()

    await screen.findByRole('status')
    expect(sent(calls)[0]?.body).toMatchObject({ amountUzs: '1000' })
    // What was said of that recording is not said of the next one being made.
    await start('Qarzni tuzatish')
    expect(screen.queryByRole('status')).toBeNull()
  })

  it('says what is wrong with what was typed, at the field, until something is typed', async () => {
    const calls = api({ [ACCOUNT]: [200, account()], [PAYMENTS]: [200, paid()] })
    open()

    await start('Qarzni tuzatish')
    review()
    const problem = screen.getByText('Summani to‘g‘ri kiriting.')
    expect(screen.getByLabelText('Summa')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('Summa')).toHaveAttribute('aria-describedby', problem.id)
    expect(screen.getByLabelText('Sabab')).toHaveAttribute('aria-invalid', 'false')
    expect(screen.getByLabelText('Sabab')).not.toHaveAttribute('aria-describedby')

    type('Summa', '200001')
    expect(screen.queryByText('Summani to‘g‘ri kiriting.')).toBeNull()
    expect(screen.getByLabelText('Summa')).toHaveAttribute('aria-invalid', 'false')
    type('Nima qilinadi', 'LESS')
    review()
    expect(screen.getByText('Bunda mijoz qarzi noldan kam bo‘lib qoladi.')).toBeInTheDocument()
    expect(screen.getByLabelText('Summa')).toHaveAttribute('aria-invalid', 'true')

    type('Summa', '5')
    review()
    expect(screen.getByText('Sababni bir qatorda yozing (2000 belgigacha).')).toBeInTheDocument()
    expect(screen.getByLabelText('Sabab')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('Summa')).toHaveAttribute('aria-invalid', 'false')
    expect(sent(calls)).toEqual([])
  })

  it('given up, sends nothing and leaves the actions as they were', async () => {
    const calls = api({ [ACCOUNT]: [200, account()], [PAYMENTS]: [200, paid()] })
    open()

    await start('Qarzni tuzatish')
    expect(actions().queryByRole('button', { name: 'Qarz to‘lovini qabul qilish' })).toBeNull()
    type('Summa', '5')
    fireEvent.click(screen.getByRole('button', { name: 'Bekor qilish' }))

    expect(screen.getByRole('button', { name: 'Qarz to‘lovini qabul qilish' })).toBeInTheDocument()
    expect(screen.queryByRole('status')).toBeNull()
    expect(sent(calls)).toEqual([])
    // Opened again, it starts empty.
    await start('Qarzni tuzatish')
    expect(screen.getByLabelText('Summa')).toHaveValue('')
  })

  it('goes back from the question to what was typed, and asks anew under a new operation', async () => {
    const calls = api({
      [ACCOUNT]: [200, account()],
      [PAYMENTS]: [200, paid()],
      [ADJUST]: done('ADJUSTMENT'),
    })
    open()

    await start('Qarzni tuzatish')
    type('Summa', '5')
    type('Sabab', 'Bir')
    review()
    fireEvent.click(screen.getByRole('button', { name: 'Orqaga' }))
    expect(screen.getByLabelText('Summa')).toHaveValue('5')
    expect(screen.getByLabelText('Sabab')).toHaveValue('Bir')
    review()
    confirm()

    await screen.findByRole('status')
    expect(sent(calls)[0]?.body).toMatchObject({ operationId: SECOND })
  })

  it('cannot be confirmed twice while the first is on its way', async () => {
    let answer: (response: Response) => void = () => undefined
    const calls = api({ [ACCOUNT]: [200, account()], [PAYMENTS]: [200, paid()] })
    const read = vi.mocked(fetch).getMockImplementation()!
    vi.mocked(fetch).mockImplementation((input, init) =>
      init?.method === 'POST'
        ? (calls.push({ method: 'POST', path: String(input), body: null, csrf: null }),
          new Promise<Response>((resolve) => (answer = resolve)))
        : read(input, init),
    )
    open()

    await start('Qarzni tuzatish')
    type('Summa', '5')
    type('Sabab', 'Bir')
    review()
    confirm()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Ha, yozilsin' })).toBeDisabled())
    expect(screen.getByRole('button', { name: 'Orqaga' })).toBeDisabled()
    fireEvent.submit(screen.getByRole('button', { name: 'Ha, yozilsin' }).closest('form')!)

    expect(sent(calls)).toHaveLength(1)
    answer(new Response(JSON.stringify(receipt({ kind: 'ADJUSTMENT' })), { status: 200 }))
    await screen.findByRole('status')
  })
})

describe('a payment of a debt', () => {
  it('is recorded with how and when it came, and nothing else unless given', async () => {
    const calls = api({
      [ACCOUNT]: [200, account({ entries: [entry({ kind: 'ADJUSTMENT', order: null })] })],
      [PAYMENTS]: [200, paid()],
      [PAY]: [200, receipt({ kind: 'PAYMENT', orderId: null })],
    })
    open()

    await start('Qarz to‘lovini qabul qilish')
    // No order was put on the debt among the movements shown: there is none to choose.
    expect(screen.queryByLabelText('Buyurtma (ixtiyoriy)')).toBeNull()
    expect(screen.getByLabelText('To‘lov usuli')).toHaveValue('CASH')
    expect(screen.getByLabelText('Pul olingan vaqt')).toHaveValue('2026-12-16T14:05')
    expect(screen.getByLabelText('Pul olingan vaqt')).toHaveAttribute('type', 'datetime-local')
    expect(screen.getByLabelText('Summa')).toHaveAttribute('type', 'text')
    type('Summa', '150 000')
    type('To‘lov usuli', 'CARD')
    type('Pul olingan vaqt', '2026-12-16T13:30')
    review()

    expect(asked()).toEqual([
      'Olingan summa150 000 so‘m',
      'To‘lov usuliKarta',
      'Pul olingan vaqt16.12.2026, 13:30',
      'Qarz bo‘ladi50 000 so‘m',
    ])
    confirm()

    await screen.findByRole('status')
    expect(sent(calls)).toEqual([
      {
        method: 'POST',
        path: `/api/admin/finance/customers/${CUSTOMER}/payments`,
        body: {
          operationId: OPERATION,
          confirmed: true,
          expectedVersion: 2,
          amountUzs: '150000',
          method: 'CARD',
          receivedAt: '2026-12-16T08:30:00.000Z',
        },
        csrf: CSRF,
      },
    ])
  })

  it('can count towards an order put on the debt, up to what is unpaid of it', async () => {
    const calls = api({
      [ACCOUNT]: [
        200,
        account({
          entries: [
            entry(),
            entry({ id: '0c000000-0000-4000-8000-000000000009' }),
            // A payment names the order it was for; that puts no order on the debt.
            entry({
              id: '0c000000-0000-4000-8000-00000000000a',
              kind: 'PAYMENT',
              amountUzs: '-5000',
              order: { id: SECOND, number: 'OBO-OTHER' },
            }),
          ],
        }),
      ],
      [PAYMENTS]: [200, paid()],
      [ORDER_MONEY]: [200, { item: finance({ paidUzs: '180000', remainingUzs: '120000' }) }],
      [PAY]: [200, receipt({ kind: 'PAYMENT' })],
    })
    open()

    await start('Qarz to‘lovini qabul qilish')
    const order = screen.getByLabelText('Buyurtma (ixtiyoriy)')
    // The order is offered once, however many movements name it.
    expect([...order.querySelectorAll('option')].map((option) => option.textContent)).toEqual([
      'Buyurtmaga bog‘lanmasin',
      NUMBER,
    ])
    expect(reads(calls, `/api/admin/finance/orders/`)).toBe(0)
    type('Buyurtma (ixtiyoriy)', ORDER)
    expect(
      await screen.findByText('Bu buyurtma bo‘yicha to‘lanmagan: 120 000 so‘m'),
    ).toBeInTheDocument()
    type('Summa', '120 001')
    review()
    expect(screen.getByText('Summa buyurtmaning to‘lanmagan qismidan katta.')).toBeInTheDocument()
    expect(screen.getByLabelText('Summa')).toHaveAttribute('aria-invalid', 'true')

    type('Summa', '120 000')
    type('Izoh (ixtiyoriy)', ' Bank orqali ')
    review()
    expect(asked()).toEqual([
      'Olingan summa120 000 so‘m',
      'To‘lov usuliNaqd',
      'Pul olingan vaqt16.12.2026, 14:05',
      `Buyurtma${NUMBER}`,
      'Qarz bo‘ladi80 000 so‘m',
      'Izoh (ixtiyoriy)Bank orqali',
    ])
    confirm()

    await screen.findByRole('status')
    expect(sent(calls)[0]?.body).toEqual({
      operationId: OPERATION,
      confirmed: true,
      expectedVersion: 2,
      amountUzs: '120000',
      method: 'CASH',
      receivedAt: '2026-12-16T09:05:00.000Z',
      reason: 'Bank orqali',
      orderId: ORDER,
    })
  })

  it('waits for what is unpaid of the order chosen, and forgets it with the order', async () => {
    const calls = api({
      [ACCOUNT]: [200, account()],
      [PAYMENTS]: [200, paid()],
      [ORDER_MONEY]: failure(404, 'NOT_FOUND'),
      [PAY]: [200, receipt({ kind: 'PAYMENT', orderId: null })],
    })
    open()

    await start('Qarz to‘lovini qabul qilish')
    type('Summa', '1 000')
    type('Buyurtma (ixtiyoriy)', ORDER)
    await waitFor(() => expect(reads(calls, `/api/admin/finance/orders/`)).toBe(1))
    review()
    expect(
      screen.getByText('Buyurtma qoldig‘i hali o‘qilmadi. Birozdan keyin qayta urinib ko‘ring.'),
    ).toBeInTheDocument()
    expect(screen.getByLabelText('Buyurtma (ixtiyoriy)')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('Summa')).toHaveAttribute('aria-invalid', 'false')

    type('Buyurtma (ixtiyoriy)', '')
    review()
    confirm()
    await screen.findByRole('status')
    expect(sent(calls)[0]?.body).not.toHaveProperty('orderId')
  })

  it.each([
    [
      'more than is owed',
      { Summa: '200 001' },
      'Bunda mijoz qarzi noldan kam bo‘lib qoladi.',
      'Summa',
    ],
    [
      'no time',
      { Summa: '5', 'Pul olingan vaqt': '' },
      'Pul olingan vaqtni kiriting.',
      'Pul olingan vaqt',
    ],
    [
      'a time to come',
      { Summa: '5', 'Pul olingan vaqt': '2026-12-16T14:07' },
      'Pul olingan vaqt kelajakda bo‘lishi mumkin emas.',
      'Pul olingan vaqt',
    ],
  ])('is not taken with %s', async (_, typed, text, field) => {
    const calls = api({ [ACCOUNT]: [200, account()], [PAYMENTS]: [200, paid()] })
    open()

    await start('Qarz to‘lovini qabul qilish')
    Object.entries(typed).forEach(([label, value]) => type(label, value))
    review()

    expect(screen.getByText(text)).toBeInTheDocument()
    expect(screen.getByLabelText(field)).toHaveAttribute('aria-invalid', 'true')
    expect(sent(calls)).toEqual([])
  })
})

describe('a refusal or a lost answer', () => {
  const adjust = async () => {
    await start('Qarzni tuzatish')
    type('Summa', '5')
    type('Sabab', 'Bir')
    review()
    confirm()
  }

  it.each([
    ['FINANCE_STALE', 'Hisob o‘zgargan. Yangi holat ko‘rsatildi, qayta tekshiring.'],
    ['OVERPAYMENT', 'Summa juda katta: qarzdan yoki buyurtma summasidan oshib ketadi.'],
    ['OPENING_EXISTS', 'Boshlang‘ich qarz allaqachon yozilgan.'],
    [
      'PAYMENT_ORDER_INVALID',
      'To‘lov faqat shu mijozning hisob-kitobi yozilgan buyurtmasiga bog‘lanadi.',
    ],
    ['MONEY_OVERFLOW', 'Mijoz qarzi juda katta bo‘lib ketadi.'],
    ['FINANCE_LIMIT', 'Bu hisob yozuvlarini administrator tekshirishi kerak.'],
  ])(
    '%s is said, the form opens again on what was typed, and the account is read again',
    async (code, text) => {
      const calls = api({
        [ACCOUNT]: [
          [200, account()],
          [200, account({ customer: { ...account().customer, version: 3 }, balanceUzs: '900' })],
        ],
        [PAYMENTS]: [200, paid()],
        [ADJUST]: [failure(409, code), done('ADJUSTMENT')],
      })
      open()

      await adjust()

      expect(await screen.findByRole('alert')).toHaveTextContent(text)
      expect(screen.getByLabelText('Summa')).toHaveValue('5')
      expect(screen.getByLabelText('Sabab')).toHaveValue('Bir')
      await waitFor(() => expect(reads(calls, `/api/admin/finance/customers/${CUSTOMER}?`)).toBe(2))
      // Asked anew, it is another operation decided on the account as it is now.
      await screen.findByText('900 so‘m')
      review()
      expect(screen.queryByRole('alert')).toBeNull()
      expect(asked()[1]).toBe('Qarz bo‘ladi905 so‘m')
      confirm()
      await screen.findByRole('status')
      expect(sent(calls)[1]?.body).toMatchObject({ operationId: SECOND, expectedVersion: 3 })
    },
  )

  it('an answer that never came is looked up: found, it was recorded', async () => {
    const calls = api({
      [ACCOUNT]: [200, account()],
      [PAYMENTS]: [200, paid()],
      [ADJUST]: [0, null],
      [LOOKUP]: done('ADJUSTMENT'),
    })
    open()

    await adjust()

    expect(await screen.findByRole('status')).toHaveTextContent('Yozildi.')
    expect(sent(calls)).toHaveLength(1)
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('not found, it was not: the question stays to be answered again', async () => {
    const calls = api({
      [ACCOUNT]: [200, account()],
      [PAYMENTS]: [200, paid()],
      [ADJUST]: [0, null],
      [LOOKUP]: failure(404, 'NOT_FOUND'),
    })
    open()

    await adjust()

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ha, yozilsin' })).toBeEnabled()
    expect(screen.queryByRole('status')).toBeNull()
    expect(sent(calls)).toHaveLength(1)
  })

  it('when the outcome cannot be learned, says so and sends the same operation again', async () => {
    const calls = api({
      [ACCOUNT]: [200, account()],
      [PAYMENTS]: [200, paid()],
      [ADJUST]: [[0, null], done('ADJUSTMENT')],
      [LOOKUP]: [0, null],
    })
    open()

    await adjust()

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Javob kelmadi: yozilgan-yozilmagani noma’lum. Qayta yuboring — ikki marta yozilmaydi.',
    )
    expect(screen.queryByRole('button', { name: 'Ha, yozilsin' })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Qayta yuborish' }))

    await screen.findByRole('status')
    expect(sent(calls)).toHaveLength(2)
    expect(sent(calls)[1]?.body).toEqual(sent(calls)[0]?.body)
  })

  it('going back from a lost answer forgets it', async () => {
    api({
      [ACCOUNT]: [200, account()],
      [PAYMENTS]: [200, paid()],
      [ADJUST]: [0, null],
      [LOOKUP]: [0, null],
    })
    open()

    await adjust()
    await screen.findByRole('alert')
    fireEvent.click(screen.getByRole('button', { name: 'Orqaga' }))

    expect(screen.queryByRole('alert')).toBeNull()
    review()
    expect(screen.getByRole('button', { name: 'Ha, yozilsin' })).toBeInTheDocument()
  })
})

describe('a payment on the account', () => {
  const corrected = payment({
    amountUzs: '50000',
    effectiveAmountUzs: '45000',
    method: 'CARD',
    receivedAt: '2026-12-16T09:00:42.123Z',
    correctionRevision: 1,
    corrections: [correction()],
  })
  const row = async () =>
    (await screen.findByText('Tuzatilgan, avval 50 000 so‘m')).closest('li') as HTMLElement

  it('shows every correction made of it', async () => {
    api({ [ACCOUNT]: [200, account()], [PAYMENTS]: [200, paid([corrected])] })
    open()

    const history = within(await row())
      .getByText('Tuzatishlar: 1')
      .closest('details') as HTMLElement
    expect(
      within(history)
        .getAllByRole('listitem')
        .map((item) => item.textContent),
    ).toEqual(['45 000 so‘m · Karta · 16.12.2026, 14:00Kam sanalgan16.12.2026, 14:30 · owner'])
  })

  it('is corrected from what it counts as now, on the account as it is', async () => {
    const calls = api({
      [ACCOUNT]: [200, account()],
      [PAYMENTS]: [
        [200, paid([corrected])],
        [
          200,
          paid([
            {
              ...corrected,
              effectiveAmountUzs: '0',
              correctionRevision: 2,
              corrections: [correction(), correction({ id: SECOND, revision: 2, amountUzs: '0' })],
            },
          ]),
        ],
      ],
      [CORRECT]: [200, receipt({ kind: 'PAYMENT_CORRECTION', correctionId: SECOND })],
    })
    open()

    fireEvent.click(within(await row()).getByRole('button', { name: 'To‘g‘rilash' }))
    const form = within(await row())
    expect(form.getByRole('heading', { name: 'To‘lovni to‘g‘rilash' })).toBeInTheDocument()
    expect(form.queryByRole('button', { name: 'To‘g‘rilash' })).toBeNull()
    expect(form.getByLabelText('Summa')).toHaveValue('45 000')
    expect(form.getByLabelText('Summa')).toBeEnabled()
    expect(form.getByLabelText('To‘lov usuli')).toHaveValue('CARD')
    expect(form.getByLabelText('Pul olingan vaqt')).toHaveValue('2026-12-16T14:00')
    fireEvent.change(form.getByLabelText('Summa'), { target: { value: '0' } })
    fireEvent.change(form.getByLabelText('Sabab'), { target: { value: 'Pul qaytarildi' } })
    review()

    expect(asked()).toEqual([
      'Summa45 000 → 0 so‘m',
      'To‘lov usuliKarta',
      'Pul olingan vaqt16.12.2026, 14:00',
      'Qarz o‘zgarishi+45 000 so‘m',
      'Qarz bo‘ladi245 000 so‘m',
      'SababPul qaytarildi',
    ])
    confirm()

    await waitFor(() => expect(sent(calls)).toHaveLength(1))
    expect(sent(calls)[0]).toEqual({
      method: 'POST',
      path: `/api/admin/finance/payments/${PAYMENT}/corrections`,
      body: {
        operationId: OPERATION,
        confirmed: true,
        expectedVersion: 2,
        expectedCorrectionRevision: 1,
        amountUzs: '0',
        method: 'CARD',
        // Not touched, the time stays the payment's own.
        receivedAt: '2026-12-16T09:00:42.123Z',
        reason: 'Pul qaytarildi',
      },
      csrf: CSRF,
    })
    // Recorded and read again as it counts now, the form is gone, the row says the payment was
    // corrected, and it can be corrected again.
    expect(
      await within(await row()).findByRole('button', { name: 'To‘g‘rilash' }),
    ).toBeInTheDocument()
    expect(within(await row()).getByText('Tuzatishlar: 2')).toBeInTheDocument()
    expect(within(await row()).getByRole('status')).toHaveTextContent(
      'To‘lov to‘g‘rilandi. Yangi holati ko‘rsatilgan.',
    )
    expect(within(await row()).queryByRole('heading', { name: 'To‘lovni to‘g‘rilash' })).toBeNull()
    expect(reads(calls, `/api/admin/finance/customers/${CUSTOMER}/payments`)).toBe(2)
    // Opened again, it starts from what the payment counts as now, and nothing is said any more.
    fireEvent.click(within(await row()).getByRole('button', { name: 'To‘g‘rilash' }))
    expect(within(await row()).getByLabelText('Summa')).toHaveValue('0')
    expect(within(await row()).getByLabelText('Sabab')).toHaveValue('')
    expect(within(await row()).queryByRole('status')).toBeNull()
    // Given up, that one was not recorded: nothing is said of it.
    fireEvent.click(within(await row()).getByRole('button', { name: 'Bekor qilish' }))
    expect(within(await row()).getByRole('button', { name: 'To‘g‘rilash' })).toBeInTheDocument()
    expect(within(await row()).queryByRole('status')).toBeNull()
  })

  it('is not corrected to more than would leave the customer owing less than nothing', async () => {
    const calls = api({ [ACCOUNT]: [200, account()], [PAYMENTS]: [200, paid([corrected])] })
    open()

    fireEvent.click(within(await row()).getByRole('button', { name: 'To‘g‘rilash' }))
    type('Summa', '245 001')
    type('Sabab', 'Ko‘p')
    review()
    expect(screen.getByText('Bunda mijoz qarzi noldan kam bo‘lib qoladi.')).toBeInTheDocument()

    type('Summa', '45000')
    review()
    expect(screen.getByText('Hech narsa o‘zgartirilmadi.')).toBeInTheDocument()
    expect(screen.getByLabelText('Summa')).toHaveAttribute('aria-invalid', 'false')
    expect(sent(calls)).toEqual([])

    fireEvent.click(screen.getByRole('button', { name: 'Bekor qilish' }))
    expect(within(await row()).getByRole('button', { name: 'To‘g‘rilash' })).toBeInTheDocument()
    expect(within(await row()).queryByRole('status')).toBeNull()
  })

  it('drops a correction half made once the payment has been corrected by someone else', async () => {
    api({
      [ACCOUNT]: [200, account()],
      [PAYMENTS]: [
        [200, paid([corrected])],
        [200, paid([{ ...corrected, effectiveAmountUzs: '40000', correctionRevision: 2 }])],
      ],
      [CORRECT]: failure(409, 'FINANCE_STALE'),
    })
    open()

    fireEvent.click(within(await row()).getByRole('button', { name: 'To‘g‘rilash' }))
    type('Summa', '1')
    type('Sabab', 'Kam')
    review()
    confirm()

    // Read again, the payment counts as something else: the form is gone and the row says why.
    expect(await within(await row()).findByRole('status')).toHaveTextContent(
      'To‘lov to‘g‘rilandi. Yangi holati ko‘rsatilgan.',
    )
    expect(screen.queryByLabelText('Summa')).toBeNull()
    // A new one starts from what the payment counts as now.
    fireEvent.click(within(await row()).getByRole('button', { name: 'To‘g‘rilash' }))
    expect(screen.getByLabelText('Summa')).toHaveValue('40 000')
    expect(screen.getByLabelText('Sabab')).toHaveValue('')
  })
})
