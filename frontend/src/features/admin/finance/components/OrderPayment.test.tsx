import { fireEvent, screen, waitFor } from '@testing-library/react'
import { Outlet } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ORDER } from '../../orders/testing'
import {
  administrator,
  api,
  CSRF,
  employee,
  failure,
  sessionOf,
  show,
} from '../../testing/workspace'
import type { Call } from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { correction, CUSTOMER, finance, OPERATION, payment, receipt, settlement } from '../testing'
import { useCustomerBalances } from '../queries'
import { OrderPayment } from './OrderPayment'

const READ = `GET /api/admin/finance/orders/${ORDER}`
const SETTLE = `POST /api/admin/finance/orders/${ORDER}/settlement`
const LOOKUP = `GET /api/admin/finance/operations/${OPERATION}`
const SECOND = '0f000000-0000-4000-8000-000000000002'
const settled = finance({
  version: 7,
  customerVersion: 2,
  paidUzs: '100000',
  remainingUzs: '200000',
  settlement: settlement(),
  payments: [payment()],
})

const LIST = 'GET /api/admin/finance/customers?page=1&limit=24'
/** Another screen's read of money, alive beside the card. */
function Elsewhere() {
  useCustomerBalances('', 1)
  return null
}

function open(signedIn = administrator, beside = false) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          {
            path: 'pay',
            element: (
              <>
                <OrderPayment orderId={ORDER} />
                {beside && <Elsewhere />}
              </>
            ),
          },
          { path: 'finance/:customerId', element: <p>the account</p> },
        ],
      },
    ],
    '/admin/pay',
  )
}
const sent = (calls: Call[]) => calls.filter((call) => call.method === 'POST')
const figures = () =>
  [...document.querySelectorAll('dl')[0]!.querySelectorAll('div')].map(
    (figure) => figure.textContent,
  )
const review = () => fireEvent.click(screen.getByRole('button', { name: 'Davom etish' }))
const confirm = () => fireEvent.click(screen.getByRole('button', { name: 'Ha, yozilsin' }))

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

describe('OrderPayment: reading', () => {
  it('shows what a completed order costs and that nothing is recorded for it yet', async () => {
    const calls = api({ [READ]: [200, { item: finance() }] })
    open()

    expect(await screen.findByText('Hisob-kitob hali yozilmagan.')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'To‘lov' })).toBeInTheDocument()
    expect(figures()).toEqual(['Jami300 000 so‘m', 'To‘landi0 so‘m', 'Qoldi300 000 so‘m'])
    expect(screen.getByRole('heading', { name: 'Hisob-kitobni yozish' })).toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'To‘lovlar' })).toBeNull()
    expect(calls.map((call) => `${call.method} ${call.path}`)).toEqual([READ])
  })

  it.each([
    [
      finance({
        ...settled,
        paidUzs: '300000',
        remainingUzs: '0',
        settlement: settlement({ mode: 'FULL' }),
      }),
      'false',
    ],
    [settled, 'true'],
  ])('marks what remains as owed only while something does', async (item, owed) => {
    api({ [READ]: [200, { item }] })
    open()

    await screen.findByRole('list', { name: 'To‘lovlar' })
    expect(document.querySelectorAll('dl')[0]!.querySelectorAll('div')[2]).toHaveAttribute(
      'data-owed',
      owed,
    )
  })

  it('shows how an order was recorded, by whom, and the payments received for it', async () => {
    api({
      [READ]: [
        200,
        {
          item: finance({
            ...settled,
            payments: [
              payment(),
              payment({
                id: '0a000000-0000-4000-8000-000000000002',
                method: 'TRANSFER',
                amountUzs: '50000',
                effectiveAmountUzs: '40000',
                correctionRevision: 2,
                receivedAt: null,
                corrections: [correction({ revision: 2, amountUzs: '40000', method: 'TRANSFER' })],
              }),
            ],
          }),
        },
      ],
    })
    open()

    expect(
      await screen.findByText(
        'Qisman to‘langan, qolgani qarzga yozilgan · 16.12.2026, 14:05 · owner',
      ),
    ).toBeInTheDocument()
    expect(figures()).toEqual(['Jami300 000 so‘m', 'To‘landi100 000 so‘m', 'Qoldi200 000 so‘m'])
    // The rows themselves: a corrected payment has a list of its own inside.
    const payments = [...screen.getByRole('list', { name: 'To‘lovlar' }).children]
    expect(payments.map((row) => row.textContent)).toEqual([
      'Naqd100 000 so‘m16.12.2026, 14:00ownerTo‘g‘rilash',
      // A payment with no time of its own shows when it was recorded.
      'O‘tkazma40 000 so‘m16.12.2026, 14:05ownerTuzatilgan, avval 50 000 so‘m' +
        // Every correction of it: what it made the payment, why, and who made it when.
        'Tuzatishlar: 1' +
        '40 000 so‘m · O‘tkazma · 16.12.2026, 14:00Kam sanalgan16.12.2026, 14:30 · owner' +
        'To‘g‘rilash',
    ])
    expect(screen.queryByRole('heading', { name: 'Hisob-kitobni yozish' })).toBeNull()
    expect(screen.getByRole('link', { name: 'Mijoz hisobini ochish' })).toHaveAttribute(
      'href',
      `/admin/finance/${CUSTOMER}`,
    )
  })

  it.each([
    ['FULL', 'To‘liq to‘langan'],
    ['CREDIT', 'To‘liq qarzga yozilgan'],
  ])('says an order recorded as %s is so', async (mode, text) => {
    api({ [READ]: [200, { item: finance({ settlement: settlement({ mode }) }) }] })
    open()

    expect(await screen.findByText(new RegExp(`^${text} · `))).toBeInTheDocument()
  })

  it.each([
    ['NEW', 'Hisob-kitob buyurtma yakunlangach yoziladi.'],
    ['DELIVERING', 'Hisob-kitob buyurtma yakunlangach yoziladi.'],
    ['CANCELLED', 'Buyurtma bekor qilingan, hisob-kitob yozilmaydi.'],
  ])('offers no settlement for an order that is %s', async (status, text) => {
    api({ [READ]: [200, { item: finance({ status }) }] })
    open()

    expect(await screen.findByText(text)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Davom etish' })).toBeNull()
  })

  it('offers no settlement for an order with payments kept from before', async () => {
    api({
      [READ]: [
        200,
        { item: finance({ paidUzs: '100000', remainingUzs: '200000', payments: [payment()] }) },
      ],
    })
    open()

    expect(
      await screen.findByText(
        'Bu buyurtma bo‘yicha avvalgi to‘lov yozuvlari bor. Hisob-kitobdan oldin ularni ko‘rib chiqish kerak.',
      ),
    ).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Davom etish' })).toBeNull()
  })

  it('links to no account for a guest order', async () => {
    api({ [READ]: [200, { item: finance({ customerId: null, customerVersion: null }) }] })
    open()

    expect(await screen.findByText('Mehmon buyurtmasi faqat to‘liq to‘lanadi.')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Mijoz hisobini ochish' })).toBeNull()
  })

  it('shows an employee nothing and asks the API nothing', async () => {
    const calls = api({})
    open(employee)

    await new Promise((resolve) => setTimeout(resolve, 30))
    expect(screen.queryByRole('heading', { name: 'To‘lov' })).toBeNull()
    expect(calls).toEqual([])
  })

  it.each([
    [failure(500, 'FINANCE_INTEGRITY'), 'Bu hisob yozuvlarini administrator tekshirishi kerak.'],
    [failure(404, 'NOT_FOUND'), 'Bunday yozuv topilmadi.'],
    [[0, null] as const, 'Amal bajarilmadi. Qayta urinib ko‘ring.'],
  ])(
    'says when the money could not be read, and reads it again when asked',
    async (answer, text) => {
      const calls = api({ [READ]: [answer, [200, { item: finance() }]] })
      open()

      expect(await screen.findByText(text)).toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: 'Qayta urinish' }))

      expect(await screen.findByText('Hisob-kitob hali yozilmagan.')).toBeInTheDocument()
      expect(screen.queryByText(text)).toBeNull()
      expect(calls).toHaveLength(2)
    },
  )

  it('asks again by itself while the API is busy', async () => {
    const calls = api({
      [READ]: [
        failure(409, 'FINANCE_BUSY'),
        failure(409, 'FINANCE_BUSY'),
        [200, { item: finance() }],
      ],
    })
    open()

    expect(await screen.findByText('Hisob-kitob hali yozilmagan.')).toBeInTheDocument()
    expect(calls).toHaveLength(3)
  })
})

describe('OrderPayment: recording', () => {
  it('records an order paid in full, after asking, and shows it recorded', async () => {
    const calls = api({
      [READ]: [
        [200, { item: finance() }],
        [200, { item: finance({ ...settled, settlement: settlement({ mode: 'FULL' }) }) }],
      ],
      [SETTLE]: [200, receipt()],
      [`GET /api/admin/orders/${ORDER}`]: failure(404, 'NOT_FOUND'),
    })
    open()

    await screen.findByText('Hisob-kitob hali yozilmagan.')
    expect(screen.getByLabelText('To‘lov turi')).toHaveValue('FULL')
    expect(screen.getByLabelText('To‘lov usuli')).toHaveValue('CASH')
    expect(screen.getByLabelText('Pul olingan vaqt')).toHaveValue('2026-12-16T14:05')
    expect(screen.queryByLabelText('Olingan summa')).toBeNull()
    review()

    expect(
      screen.getByText('Hisob-kitob shunday yozilsinmi? Keyin uni o‘zgartirib bo‘lmaydi.'),
    ).toBeInTheDocument()
    expect([...document.querySelectorAll('form dl div')].map((line) => line.textContent)).toEqual([
      'To‘lov turiTo‘liq to‘landi',
      'Olingan summa300 000 so‘m',
      'Qarzga yoziladi0 so‘m',
      'To‘lov usuliNaqd',
      'Pul olingan vaqt16.12.2026, 14:05',
    ])
    expect(sent(calls)).toEqual([])
    confirm()

    expect(await screen.findByText(/^To‘liq to‘langan · /)).toBeInTheDocument()
    expect(sent(calls)).toEqual([
      {
        method: 'POST',
        path: `/api/admin/finance/orders/${ORDER}/settlement`,
        csrf: CSRF,
        body: {
          operationId: OPERATION,
          confirmed: true,
          expectedVersion: 6,
          expectedRevision: 1,
          mode: 'FULL',
          paidUzs: '300000',
          method: 'CASH',
          receivedAt: '2026-12-16T09:05:00.000Z',
        },
      },
    ])
    expect(screen.queryByRole('alert')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Davom etish' })).toBeNull()
  })

  it('records a part payment with what was typed, and says what will be owed', async () => {
    const calls = api({
      [READ]: [200, { item: finance({ currentRevision: 3 }) }],
      [SETTLE]: [200, receipt()],
    })
    open()

    await screen.findByText('Hisob-kitob hali yozilmagan.')
    fireEvent.change(screen.getByLabelText('To‘lov turi'), { target: { value: 'PARTIAL' } })
    fireEvent.change(screen.getByLabelText('Olingan summa'), { target: { value: '100 000' } })
    fireEvent.change(screen.getByLabelText('To‘lov usuli'), { target: { value: 'CARD' } })
    fireEvent.change(screen.getByLabelText('Pul olingan vaqt'), {
      target: { value: '2026-12-15T18:30' },
    })
    review()

    expect([...document.querySelectorAll('form dl div')].map((line) => line.textContent)).toEqual([
      'To‘lov turiQisman to‘landi',
      'Olingan summa100 000 so‘m',
      'Qarzga yoziladi200 000 so‘m',
      'To‘lov usuliKarta',
      'Pul olingan vaqt15.12.2026, 18:30',
    ])
    confirm()

    await waitFor(() => expect(sent(calls)).toHaveLength(1))
    expect(sent(calls)[0]?.body).toEqual({
      operationId: OPERATION,
      confirmed: true,
      expectedVersion: 6,
      expectedRevision: 3,
      mode: 'PARTIAL',
      paidUzs: '100000',
      method: 'CARD',
      receivedAt: '2026-12-15T13:30:00.000Z',
    })
  })

  it('records an order on credit with no method and no time', async () => {
    const calls = api({ [READ]: [200, { item: finance() }], [SETTLE]: [200, receipt()] })
    open()

    await screen.findByText('Hisob-kitob hali yozilmagan.')
    fireEvent.change(screen.getByLabelText('To‘lov turi'), { target: { value: 'CREDIT' } })
    expect(screen.queryByLabelText('To‘lov usuli')).toBeNull()
    expect(screen.queryByLabelText('Pul olingan vaqt')).toBeNull()
    expect(screen.queryByLabelText('Olingan summa')).toBeNull()
    review()

    expect([...document.querySelectorAll('form dl div')].map((line) => line.textContent)).toEqual([
      'To‘lov turiQarzga',
      'Olingan summa0 so‘m',
      'Qarzga yoziladi300 000 so‘m',
    ])
    confirm()

    await waitFor(() => expect(sent(calls)).toHaveLength(1))
    expect(sent(calls)[0]?.body).toMatchObject({
      mode: 'CREDIT',
      paidUzs: '0',
      method: null,
      receivedAt: null,
    })
  })

  it('lets a guest order only be paid in full', async () => {
    const calls = api({
      [READ]: [200, { item: finance({ customerId: null, customerVersion: null }) }],
      [SETTLE]: [200, receipt({ customerId: null })],
    })
    open()

    await screen.findByText('Mehmon buyurtmasi faqat to‘liq to‘lanadi.')
    expect(screen.getByLabelText('To‘lov turi')).toBeDisabled()
    expect(screen.getByLabelText('To‘lov turi')).toHaveValue('FULL')
    review()
    confirm()

    await waitFor(() => expect(sent(calls)).toHaveLength(1))
    expect(sent(calls)[0]?.body).toMatchObject({ mode: 'FULL', paidUzs: '300000' })
  })

  it.each([
    ['', 'Summa noldan katta va buyurtma summasidan kichik bo‘lsin.'],
    ['300000', 'Summa noldan katta va buyurtma summasidan kichik bo‘lsin.'],
    ['yuz ming', 'Summa noldan katta va buyurtma summasidan kichik bo‘lsin.'],
  ])('does not ask to confirm a part payment of %j', async (typed, text) => {
    const calls = api({ [READ]: [200, { item: finance() }] })
    open()

    await screen.findByText('Hisob-kitob hali yozilmagan.')
    fireEvent.change(screen.getByLabelText('To‘lov turi'), { target: { value: 'PARTIAL' } })
    fireEvent.change(screen.getByLabelText('Olingan summa'), { target: { value: typed } })
    review()

    expect(screen.getByText(text)).toBeInTheDocument()
    expect(screen.getByLabelText('Olingan summa')).toHaveAccessibleDescription(text)
    expect(screen.getByLabelText('Olingan summa')).toBeInvalid()
    expect(screen.queryByRole('button', { name: 'Ha, yozilsin' })).toBeNull()
    // Typing again takes the complaint away.
    fireEvent.change(screen.getByLabelText('Olingan summa'), { target: { value: '5' } })
    expect(screen.queryByText(text)).toBeNull()
    expect(sent(calls)).toEqual([])
  })

  it.each([
    ['', 'Pul olingan vaqtni kiriting.'],
    ['2026-12-16T14:07', 'Pul olingan vaqt kelajakda bo‘lishi mumkin emas.'],
  ])('does not ask to confirm money received at %j', async (typed, text) => {
    api({ [READ]: [200, { item: finance() }] })
    open()

    await screen.findByText('Hisob-kitob hali yozilmagan.')
    fireEvent.change(screen.getByLabelText('Pul olingan vaqt'), { target: { value: typed } })
    review()

    expect(screen.getByText(text)).toBeInTheDocument()
    expect(screen.getByLabelText('Pul olingan vaqt')).toHaveAccessibleDescription(text)
    expect(screen.getByLabelText('Pul olingan vaqt')).toBeInvalid()
    expect(screen.queryByRole('button', { name: 'Ha, yozilsin' })).toBeNull()
  })

  it('goes back from the question to what was typed, and asks anew under a new operation', async () => {
    const calls = api({ [READ]: [200, { item: finance() }], [SETTLE]: [200, receipt()] })
    open()

    await screen.findByText('Hisob-kitob hali yozilmagan.')
    fireEvent.change(screen.getByLabelText('To‘lov turi'), { target: { value: 'PARTIAL' } })
    fireEvent.change(screen.getByLabelText('Olingan summa'), { target: { value: '100000' } })
    review()
    fireEvent.click(screen.getByRole('button', { name: 'Orqaga' }))

    expect(screen.getByLabelText('Olingan summa')).toHaveValue('100000')
    expect(sent(calls)).toEqual([])
    fireEvent.change(screen.getByLabelText('Olingan summa'), { target: { value: '120000' } })
    review()
    confirm()

    await waitFor(() => expect(sent(calls)).toHaveLength(1))
    expect(sent(calls)[0]?.body).toMatchObject({ operationId: SECOND, paidUzs: '120000' })
  })

  it('cannot be confirmed twice while the first is on its way', async () => {
    let answer: (response: Response) => void = () => undefined
    const calls = api({ [READ]: [200, { item: finance() }] })
    const stand = vi.mocked(fetch).getMockImplementation()!
    vi.mocked(fetch).mockImplementation((input, init) =>
      init?.method === 'POST'
        ? (void stand(input, init).catch(() => undefined),
          new Promise<Response>((resolve) => (answer = resolve)))
        : stand(input, init),
    )
    open()

    await screen.findByText('Hisob-kitob hali yozilmagan.')
    review()
    confirm()

    await waitFor(() => expect(screen.getByRole('button', { name: 'Ha, yozilsin' })).toBeDisabled())
    expect(screen.getByRole('button', { name: 'Orqaga' })).toBeDisabled()
    fireEvent.submit(screen.getByRole('button', { name: 'Ha, yozilsin' }).closest('form')!)
    answer(new Response(JSON.stringify(receipt()), { status: 200 }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Ha, yozilsin' })).toBeEnabled())
    expect(sent(calls)).toHaveLength(1)
  })
})

describe('OrderPayment: refusals and lost answers', () => {
  it.each([
    ['INVALID_SETTLEMENT', 409, 'Summa noldan katta va buyurtma summasidan kichik bo‘lsin.'],
    ['GUEST_DEBT_FORBIDDEN', 409, 'Mehmon buyurtmasi faqat to‘liq to‘lanadi.'],
    ['INVALID_PAYMENT_TIME', 400, 'Pul olingan vaqt kelajakda bo‘lishi mumkin emas.'],
    ['MONEY_OVERFLOW', 400, 'Mijoz qarzi juda katta bo‘lib ketadi.'],
    ['FINANCE_LIMIT', 409, 'Bu hisob yozuvlarini administrator tekshirishi kerak.'],
    ['ORDER_LIMIT', 409, 'Bu buyurtmani boshqa o‘zgartirib bo‘lmaydi.'],
    ['INVALID_REQUEST', 400, 'So‘rov qabul qilinmadi. Maydonlarni tekshiring.'],
    ['FORBIDDEN', 403, 'Bu bo‘lim faqat administrator uchun.'],
    ['SOMETHING_NEW', 409, 'Amal bajarilmadi. Qayta urinib ko‘ring.'],
  ])(
    'explains a refusal with %s and opens the form again as it was typed',
    async (code, status, text) => {
      const calls = api({ [READ]: [200, { item: finance() }], [SETTLE]: failure(status, code) })
      open()

      await screen.findByText('Hisob-kitob hali yozilmagan.')
      fireEvent.change(screen.getByLabelText('To‘lov usuli'), { target: { value: 'TRANSFER' } })
      review()
      confirm()

      expect(await screen.findByRole('alert')).toHaveTextContent(text)
      expect(await screen.findByRole('button', { name: 'Davom etish' })).toBeEnabled()
      expect(screen.getByLabelText('To‘lov usuli')).toHaveValue('TRANSFER')
      // A refusal is certain: nothing is looked up.
      expect(calls.filter((call) => call.path.includes('/operations/'))).toEqual([])
      // Starting again forgets it.
      review()
      await waitFor(() => expect(screen.queryByRole('alert')).toBeNull())
    },
  )

  it.each([
    ['ORDER_STALE', 'Buyurtma o‘zgargan. Yangi holatini ko‘rib, qayta urinib ko‘ring.'],
    ['ORDER_SETTLED', 'Bu buyurtma bo‘yicha hisob-kitob allaqachon yozilgan.'],
    ['ORDER_NOT_COMPLETED', 'Hisob-kitob faqat yakunlangan buyurtma uchun yoziladi.'],
    [
      'FINANCE_LEGACY_REVIEW',
      'Bu buyurtma bo‘yicha avvalgi to‘lov yozuvlari bor. Hisob-kitobdan oldin ularni ko‘rib chiqish kerak.',
    ],
  ])('after %s reads the order again and still says why nothing happened', async (code, text) => {
    api({
      [READ]: [
        [200, { item: finance() }],
        [200, { item: settled }],
      ],
      [SETTLE]: failure(409, code),
    })
    open()

    await screen.findByText('Hisob-kitob hali yozilmagan.')
    review()
    confirm()

    expect(await screen.findByText(/^Qisman to‘langan, /)).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent(text)
    expect(screen.queryByRole('button', { name: 'Davom etish' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Ha, yozilsin' })).toBeNull()
  })

  it.each([
    ['no answer came', [0, null] as const],
    ['the API failed', failure(500, 'INTERNAL_ERROR')],
    ['the API was busy', failure(409, 'FINANCE_BUSY')],
    ['the answer could not be read', [200, { unexpected: true }] as const],
  ])('when %s, finds the recording by its operation and counts it as made', async (_, answer) => {
    const calls = api({
      [READ]: [
        [200, { item: finance() }],
        [200, { item: settled }],
      ],
      [SETTLE]: answer,
      [LOOKUP]: [200, receipt()],
    })
    open()

    await screen.findByText('Hisob-kitob hali yozilmagan.')
    review()
    confirm()

    expect(await screen.findByText(/^Qisman to‘langan, /)).toBeInTheDocument()
    expect(screen.queryByRole('alert')).toBeNull()
    expect(calls.map((call) => `${call.method} ${call.path}`)).toEqual([READ, SETTLE, LOOKUP, READ])
  })

  it.each([
    ['no answer came', [0, null] as const, 'Amal bajarilmadi. Qayta urinib ko‘ring.'],
    [
      'the API was busy',
      failure(409, 'FINANCE_BUSY'),
      'Moliya yozuvlari band. Birozdan keyin qayta urinib ko‘ring.',
    ],
  ])(
    'when %s and nothing was recorded, says so and sends the same operation when asked again',
    async (_, answer, text) => {
      const calls = api({
        [READ]: [200, { item: finance() }],
        [SETTLE]: [answer, [200, receipt()]],
        [LOOKUP]: failure(404, 'NOT_FOUND'),
      })
      open()

      await screen.findByText('Hisob-kitob hali yozilmagan.')
      review()
      confirm()

      expect(await screen.findByRole('alert')).toHaveTextContent(text)
      // What was being confirmed is still there to be confirmed.
      confirm()

      await waitFor(() => expect(sent(calls)).toHaveLength(2))
      expect(sent(calls)[1]?.body).toEqual(sent(calls)[0]?.body)
      expect(sent(calls)[1]?.body).toMatchObject({ operationId: OPERATION })
      await waitFor(() => expect(screen.queryByRole('alert')).toBeNull())
    },
  )

  it('when the outcome cannot be learned, says so and sends the same operation again', async () => {
    const calls = api({
      [READ]: [200, { item: finance() }],
      [SETTLE]: [
        [0, null],
        [200, receipt()],
      ],
      [LOOKUP]: [0, null],
    })
    open()

    await screen.findByText('Hisob-kitob hali yozilmagan.')
    review()
    confirm()

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Javob kelmadi: yozilgan-yozilmagani noma’lum. Qayta yuboring — ikki marta yozilmaydi.',
    )
    expect(screen.queryByRole('button', { name: 'Ha, yozilsin' })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Qayta yuborish' }))

    await waitFor(() => expect(sent(calls)).toHaveLength(2))
    expect(sent(calls)[1]?.body).toEqual(sent(calls)[0]?.body)
    await waitFor(() => expect(screen.queryByRole('alert')).toBeNull())
  })

  it('has every other read of money made again once it is recorded', async () => {
    const calls = api({
      [READ]: [200, { item: finance() }],
      [SETTLE]: [200, receipt()],
      [LIST]: [200, { items: [], page: 1, limit: 24, total: 0, totalPages: 0 }],
    })
    open(administrator, true)

    await screen.findByText('Hisob-kitob hali yozilmagan.')
    await waitFor(() =>
      expect(calls.filter((call) => call.path.endsWith('limit=24'))).toHaveLength(1),
    )
    review()
    confirm()

    await waitFor(() =>
      expect(calls.filter((call) => call.path.endsWith('limit=24'))).toHaveLength(2),
    )
  })

  it('reads the order and its money again whatever the outcome', async () => {
    const calls = api({
      [READ]: [200, { item: finance() }],
      [SETTLE]: failure(409, 'INVALID_SETTLEMENT'),
    })
    open()

    await screen.findByText('Hisob-kitob hali yozilmagan.')
    review()
    confirm()

    await screen.findByRole('alert')
    await waitFor(() =>
      expect(calls.filter((call) => `${call.method} ${call.path}` === READ)).toHaveLength(2),
    )
  })
})
