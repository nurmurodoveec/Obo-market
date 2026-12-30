import { fireEvent, screen, waitFor } from '@testing-library/react'
import { Outlet } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ORDER } from '../../orders/testing'
import { administrator, api, CSRF, failure, sessionOf, show } from '../../testing/workspace'
import type { Call } from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { correction, finance, OPERATION, payment, PAYMENT, receipt, settlement } from '../testing'
import { OrderPayment } from './OrderPayment'

const READ = `GET /api/admin/finance/orders/${ORDER}`
const CORRECT = `POST /api/admin/finance/payments/${PAYMENT}/corrections`
const settled = (patch: Record<string, unknown> = {}) => ({
  item: finance({
    version: 7,
    customerVersion: 4,
    paidUzs: '100000',
    remainingUzs: '200000',
    settlement: settlement(),
    payments: [payment()],
    ...patch,
  }),
})

function open() {
  const workspace: Workspace = { session: sessionOf(administrator) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { path: 'pay', element: <OrderPayment orderId={ORDER} /> },
          { path: 'finance/:customerId', element: <p>the account</p> },
        ],
      },
    ],
    '/admin/pay',
  )
}
const sent = (calls: Call[]) => calls.filter((call) => call.method === 'POST')
const start = async () =>
  fireEvent.click(await screen.findByRole('button', { name: 'To‘g‘rilash' }))
const type = (label: string, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } })
const review = () => fireEvent.click(screen.getByRole('button', { name: 'Davom etish' }))
const confirm = () => fireEvent.click(screen.getByRole('button', { name: 'Ha, yozilsin' }))
const asked = () => [...document.querySelectorAll('form dl > div')].map((row) => row.textContent)

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-12-16T09:05:30.000Z'))
  vi.spyOn(crypto, 'randomUUID').mockReturnValueOnce(OPERATION)
})
afterEach(() => {
  vi.useRealTimers()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

describe('a payment on the order page', () => {
  it('is corrected on the version of the customer account, and the order is read again', async () => {
    const calls = api({
      [READ]: [
        settled(),
        settled({
          paidUzs: '90000',
          remainingUzs: '210000',
          payments: [
            payment({
              effectiveAmountUzs: '90000',
              method: 'TRANSFER',
              correctionRevision: 1,
              corrections: [correction({ amountUzs: '90000', method: 'TRANSFER' })],
            }),
          ],
        }),
      ].map((body) => [200, body] as const),
      [CORRECT]: [200, receipt({ kind: 'PAYMENT_CORRECTION', correctionId: OPERATION })],
    })
    open()

    await start()
    expect(screen.getByLabelText('Summa')).toHaveValue('100 000')
    type('Summa', '90 000')
    type('To‘lov usuli', 'TRANSFER')
    type('Pul olingan vaqt', '2026-12-16T13:45')
    type('Sabab', ' Kam sanalgan ')
    review()

    // What the customer owes is not shown on this page: only by how much it moves.
    expect(asked()).toEqual([
      'Summa100 000 → 90 000 so‘m',
      'To‘lov usuliO‘tkazma',
      'Pul olingan vaqt16.12.2026, 13:45',
      'Qarz o‘zgarishi+10 000 so‘m',
      'SababKam sanalgan',
    ])
    confirm()

    expect(await screen.findByText('210 000 so‘m')).toBeInTheDocument()
    // Read again as corrected, the payment shows no form any more and says what happened.
    expect(await screen.findByRole('status')).toHaveTextContent(
      'To‘lov to‘g‘rilandi. Yangi holati ko‘rsatilgan.',
    )
    expect(screen.queryByLabelText('Summa')).toBeNull()
    expect(screen.getByRole('button', { name: 'To‘g‘rilash' })).toBeInTheDocument()
    expect(sent(calls)).toEqual([
      {
        method: 'POST',
        path: `/api/admin/finance/payments/${PAYMENT}/corrections`,
        body: {
          operationId: OPERATION,
          confirmed: true,
          expectedVersion: 4,
          expectedCorrectionRevision: 0,
          amountUzs: '90000',
          method: 'TRANSFER',
          receivedAt: '2026-12-16T08:45:00.000Z',
          reason: 'Kam sanalgan',
        },
        csrf: CSRF,
      },
    ])
  })

  it('to more lowers the debt, and is no more than the order costs', async () => {
    const calls = api({ [READ]: [200, settled()] })
    open()

    await start()
    type('Summa', '300 001')
    type('Sabab', 'Ko‘p')
    review()
    expect(screen.getByText('Summa buyurtmaning to‘lanmagan qismidan katta.')).toBeInTheDocument()
    expect(screen.getByLabelText('Summa')).toHaveAttribute('aria-invalid', 'true')

    type('Summa', '300 000')
    review()
    expect(asked()).toEqual([
      'Summa100 000 → 300 000 so‘m',
      'To‘lov usuliNaqd',
      'Pul olingan vaqt16.12.2026, 14:00',
      'Qarz o‘zgarishi−200 000 so‘m',
      'SababKo‘p',
    ])
    expect(sent(calls)).toEqual([])
  })

  it('of a guest keeps its amount and is decided on the version of the order', async () => {
    const calls = api({
      [READ]: [
        200,
        settled({
          customerId: null,
          customerVersion: null,
          paidUzs: '300000',
          remainingUzs: '0',
          settlement: settlement({ mode: 'FULL', initialPaidUzs: '300000' }),
          payments: [payment({ amountUzs: '300000', effectiveAmountUzs: '300000' })],
        }),
      ],
      [CORRECT]: [200, receipt({ kind: 'PAYMENT_CORRECTION', customerId: null })],
    })
    open()

    await start()
    expect(screen.getByLabelText('Summa')).toBeDisabled()
    expect(
      screen.getByText('Mehmon to‘lovining summasi o‘zgartirilmaydi, faqat usuli va vaqti.'),
    ).toBeInTheDocument()
    type('To‘lov usuli', 'CARD')
    type('Sabab', 'Karta edi')
    review()
    expect(asked()).toEqual([
      'Summa300 000 → 300 000 so‘m',
      'To‘lov usuliKarta',
      'Pul olingan vaqt16.12.2026, 14:00',
      'SababKarta edi',
    ])
    confirm()

    await waitFor(() => expect(sent(calls)).toHaveLength(1))
    expect(sent(calls)[0]?.body).toEqual({
      operationId: OPERATION,
      confirmed: true,
      expectedVersion: 7,
      expectedCorrectionRevision: 0,
      amountUzs: '300000',
      method: 'CARD',
      receivedAt: '2026-12-16T09:00:00.000Z',
      reason: 'Karta edi',
    })
  })

  it('says nothing about a guest for a customer payment', async () => {
    api({ [READ]: [200, settled()] })
    open()

    await start()
    expect(screen.getByLabelText('Summa')).toBeEnabled()
    expect(screen.queryByText(/Mehmon to‘lovining/)).toBeNull()
  })

  it.each([
    ['PAYMENT_UNCHANGED', 'Hech narsa o‘zgartirilmadi.'],
    [
      'GUEST_PAYMENT_CORRECTION_UNSUPPORTED',
      'Mehmon to‘lovining summasi o‘zgartirilmaydi, faqat usuli va vaqti.',
    ],
    ['FINANCE_STALE', 'Hisob o‘zgargan. Yangi holat ko‘rsatildi, qayta tekshiring.'],
  ])('refused with %s, says so and opens the form again', async (code, text) => {
    api({ [READ]: [200, settled()], [CORRECT]: failure(409, code) })
    open()

    await start()
    type('Summa', '90 000')
    type('Sabab', 'Kam')
    review()
    confirm()

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(screen.getByLabelText('Summa')).toHaveValue('90 000')
  })
})
