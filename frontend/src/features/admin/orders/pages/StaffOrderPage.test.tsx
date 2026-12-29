import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Outlet } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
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
import { created, line, NUMBER, order, ORDER } from '../testing'
import { StaffOrderPage } from './StaffOrderPage'

const READ = `GET /api/admin/orders/${ORDER}`
const MOVE = `POST /api/admin/orders/${ORDER}/transitions`
const CORRECT = `POST /api/admin/orders/${ORDER}/corrections`
const gathered = [line({ fulfilledQuantity: 2, fulfillmentSource: 'WAREHOUSE' })]

function open(signedIn = administrator, state: unknown = { from: '?status=NEW' }, id = ORDER) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { path: 'orders', element: <p>the list</p> },
          { path: 'orders/:id', element: <StaffOrderPage /> },
          { path: 'orders/:id/print', element: <p>the sheet</p> },
        ],
      },
    ],
    `/admin/orders/${id}`,
    state,
  )
}
const changes = (calls: Call[]) => calls.filter((call) => call.method !== 'GET')
const step = (name: string) => screen.findByRole('button', { name })
const yes = () => fireEvent.click(screen.getByRole('button', { name: 'Ha' }))

afterEach(() => vi.unstubAllGlobals())

describe('StaffOrderPage: reading', () => {
  it('shows the order, who placed it, what was ordered and what happened to it', async () => {
    api({
      [READ]: [
        200,
        {
          item: order({
            status: 'PREPARING',
            version: 3,
            deliveryMethod: 'DRIVER',
            requestedAt: '2026-12-16T05:30:00.000Z',
            fulfillment: {
              contactName: 'Aziz',
              contactPhone: '+998901234567',
              carNumber: '01A123BC',
              deliveryAddress: 'Chilonzor 5',
              deliveryDetails: null,
              note: 'Ertalab',
            },
            items: [
              line({ fulfilledQuantity: 1, fulfillmentSource: 'STORE' }),
              line({ position: 2, sku: 'SUGAR-1', nameUz: 'Shakar', quantity: 1, unit: 'PIECE' }),
            ],
            events: [
              created,
              {
                id: '0e000000-0000-4000-8000-000000000002',
                action: 'ORDER_STATUS_CHANGED',
                fromStatus: 'NEW',
                toStatus: 'CONFIRMED',
                reason: 'Telefonda tasdiqlandi',
                createdAt: '2026-12-15T14:20:00.000Z',
                actor: { id: administrator.id, role: 'ADMIN', label: 'Obo Admin' },
              },
              {
                id: '0e000000-0000-4000-8000-000000000003',
                action: 'PAYMENT_RECORDED',
                fromStatus: null,
                toStatus: null,
                reason: null,
                createdAt: '2026-12-15T14:30:00.000Z',
                actor: null,
              },
            ],
          }),
        },
      ],
    })
    open()

    expect(await screen.findByLabelText(NUMBER)).toBeInTheDocument()
    const facts = document.body.textContent
    for (const fact of [
      'Yig‘ilmoqda',
      'Yuborilgan vaqt15.12.2026, 19:06',
      'Kim rasmiylashtirganMijoz',
      'MijozAziz Karimov · +998901234567',
      'Olish usuliHaydovchi orqali yetkazish',
      'So‘ralgan vaqt16.12.2026, 10:30',
      'Avtomobil raqami01A123BC',
      'Manzil / mo‘ljalChilonzor 5',
      'Buyurtma izohiErtalab',
    ]) {
      expect(facts).toContain(fact)
    }
    const lines = within(screen.getByRole('region', { name: 'Tovarlar' })).getAllByRole('listitem')
    expect(lines[0]).toHaveTextContent('Qora choy · TEA-100')
    expect(lines[0]).toHaveTextContent('2 × quti · 150 000 so‘m · Yig‘ildi: 1 / 2 (do‘kondan)')
    expect(lines[1]).toHaveTextContent('1 × dona · 150 000 so‘m · Yig‘ildi: 0 / 1')
    expect(screen.getByRole('region', { name: 'Tovarlar' })).toHaveTextContent('Jami300 000 so‘m')
    const history = within(screen.getByRole('region', { name: 'Tarix' })).getAllByRole('listitem')
    expect(history.map((event) => event.textContent)).toEqual([
      'Buyurtma berildi15.12.2026, 19:06',
      'Yangi → Tasdiqlangan15.12.2026, 19:20 · Obo AdminTelefonda tasdiqlandi',
      'O‘zgarish15.12.2026, 19:30',
    ])
    // Back leads to the list as it was left; the sheet can be printed once confirmed.
    expect(screen.getByRole('link', { name: 'Buyurtmalar' })).toHaveAttribute(
      'href',
      '/admin/orders?status=NEW',
    )
    expect(screen.getByRole('link', { name: 'Yig‘ish varaqasi' })).toHaveAttribute(
      'href',
      `/admin/orders/${ORDER}/print`,
    )
  })

  it('leads back to the whole list when it was opened from elsewhere', async () => {
    api({ [READ]: [200, { item: order() }] })
    open(administrator, null)

    await screen.findByLabelText(NUMBER)
    expect(screen.getByRole('link', { name: 'Buyurtmalar' })).toHaveAttribute(
      'href',
      '/admin/orders',
    )
    // A new order has no sheet yet.
    expect(screen.queryByRole('link', { name: 'Yig‘ish varaqasi' })).toBeNull()
  })

  it.each([
    [404, 'NOT_FOUND'],
    [400, 'INVALID_REQUEST'],
  ])('says the order was not found on %s', async (status, code) => {
    api({ [READ]: failure(status, code) })
    open()

    expect(await screen.findByText('Buyurtma topilmadi.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Qayta urinish' })).toBeNull()
  })

  it('tells an employee without the permission so', async () => {
    api({ [READ]: failure(403, 'FORBIDDEN') })
    open(employee)

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Buyurtmalarni ko‘rishga ruxsatingiz yo‘q.',
    )
  })

  it('offers to try again when the order could not be read', async () => {
    api({ [READ]: [failure(500, 'INTERNAL'), [200, { item: order() }]] })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Qayta urinish' }))

    expect(await screen.findByLabelText(NUMBER)).toBeInTheDocument()
  })
})

describe('StaffOrderPage: the next step', () => {
  it.each([
    ['NEW', 'STORE', 'Tasdiqlash', 'CONFIRMED', 'Yangi → Tasdiqlangan. Davom etasizmi?'],
    [
      'CONFIRMED',
      'STORE',
      'Yig‘ishni boshlash',
      'PREPARING',
      'Tasdiqlangan → Yig‘ilmoqda. Davom etasizmi?',
    ],
    [
      'PREPARING',
      'STORE',
      'Tayyor deb belgilash',
      'READY',
      'Yig‘ilmoqda → Tayyor. Davom etasizmi?',
    ],
    ['READY', 'STORE', 'Yakunlash', 'COMPLETED', 'Tayyor → Yakunlangan. Davom etasizmi?'],
    [
      'READY',
      'DRIVER',
      'Yetkazishga berish',
      'DELIVERING',
      'Tayyor → Yetkazilmoqda. Davom etasizmi?',
    ],
    [
      'DELIVERING',
      'DRIVER',
      'Yakunlash',
      'COMPLETED',
      'Yetkazilmoqda → Yakunlangan. Davom etasizmi?',
    ],
  ])(
    'from %s (%s) offers “%s”, asks first, and sends %s with the version shown',
    async (status, deliveryMethod, button, next, question) => {
      const shown = order({ status, deliveryMethod, version: 4, items: gathered })
      const calls = api({
        [READ]: [200, { item: shown }],
        [MOVE]: [200, { item: { ...shown, status: next, version: 5 } }],
      })
      open()

      fireEvent.click(await step(button))
      // Nothing is sent until the question is answered.
      expect(screen.getByText(question)).toBeInTheDocument()
      expect(changes(calls)).toEqual([])
      yes()

      await waitFor(() => expect(changes(calls)).toHaveLength(1))
      expect(changes(calls)[0]).toEqual({
        method: 'POST',
        path: `/api/admin/orders/${ORDER}/transitions`,
        body: { expectedVersion: 4, status: next },
        csrf: CSRF,
      })
    },
  )

  it('shows the order as it is after the change, and decides the next one on its new version', async () => {
    const confirmed = { item: order({ status: 'CONFIRMED', version: 2 }) }
    const calls = api({
      [READ]: [
        [200, { item: order() }],
        [200, confirmed],
      ],
      [MOVE]: [200, confirmed],
    })
    open()

    fireEvent.click(await step('Tasdiqlash'))
    yes()

    expect(await step('Yig‘ishni boshlash')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Tasdiqlash' })).toBeNull()
    expect(screen.getByRole('link', { name: 'Yig‘ish varaqasi' })).toBeInTheDocument()
    // The next change is decided on the new version.
    fireEvent.click(screen.getByRole('button', { name: 'Yig‘ishni boshlash' }))
    yes()
    await waitFor(() => expect(changes(calls)).toHaveLength(2))
    expect(changes(calls)[1]?.body).toEqual({ expectedVersion: 2, status: 'PREPARING' })
  })

  it('changes nothing when the answer is no', async () => {
    const calls = api({ [READ]: [200, { item: order() }] })
    open()

    fireEvent.click(await step('Tasdiqlash'))
    fireEvent.click(screen.getByRole('button', { name: 'Yo‘q' }))

    expect(await step('Tasdiqlash')).toBeInTheDocument()
    expect(changes(calls)).toEqual([])
  })

  it('does not offer “ready” until every line is gathered, and says why', async () => {
    api({ [READ]: [200, { item: order({ status: 'PREPARING', version: 3 }) }] })
    open()

    expect(await step('Tayyor deb belgilash')).toBeDisabled()
    expect(
      screen.getByText(
        'Har bir qator to‘liq yig‘ilgan deb belgilanmaguncha buyurtmani tayyor deb bo‘lmaydi.',
      ),
    ).toBeInTheDocument()
    // It can still be cancelled.
    expect(screen.getByRole('button', { name: 'Buyurtmani bekor qilish' })).toBeEnabled()
  })

  it('cancels only with a reason, which it sends trimmed', async () => {
    const shown = order({ status: 'CONFIRMED', version: 2 })
    const cancelled = { item: { ...shown, status: 'CANCELLED', version: 3 } }
    const calls = api({
      [READ]: [
        [200, { item: shown }],
        [200, cancelled],
      ],
      [MOVE]: [200, cancelled],
    })
    open()

    fireEvent.click(await step('Buyurtmani bekor qilish'))
    expect(
      screen.getByText('Buyurtma bekor qilinadi. Buni qaytarib bo‘lmaydi.'),
    ).toBeInTheDocument()
    const reason = screen.getByLabelText('Bekor qilish sababi')
    expect(reason).toBeRequired()
    expect(reason).toHaveAttribute('maxlength', '2000')
    // Spaces alone are no reason.
    fireEvent.change(reason, { target: { value: '   ' } })
    expect(reason).toBeInvalid()
    fireEvent.change(reason, { target: { value: '  Mijoz voz kechdi  ' } })
    expect(reason).toBeValid()
    yes()

    await waitFor(() => expect(changes(calls)).toHaveLength(1))
    expect(changes(calls)[0]?.body).toEqual({
      expectedVersion: 2,
      status: 'CANCELLED',
      reason: 'Mijoz voz kechdi',
    })
    // A cancelled order offers nothing more, and has no sheet.
    await waitFor(() => expect(screen.queryByRole('region', { name: 'Keyingi qadam' })).toBeNull())
    expect(screen.queryByRole('link', { name: 'Yig‘ish varaqasi' })).toBeNull()
  })

  it.each(['COMPLETED', 'CANCELLED', 'ISSUED'])(
    'offers nothing for an order that is %s',
    async (status) => {
      api({ [READ]: [200, { item: order({ status, version: 6 }) }] })
      open()

      await screen.findByLabelText(NUMBER)
      expect(screen.queryByRole('region', { name: 'Keyingi qadam' })).toBeNull()
      expect(screen.queryByRole('button', { name: 'Buyurtmani bekor qilish' })).toBeNull()
    },
  )

  it('when someone else changed the order meanwhile, says so and shows it as it is now', async () => {
    const calls = api({
      [READ]: [
        [200, { item: order() }],
        [200, { item: order({ status: 'CANCELLED', version: 2 }) }],
      ],
      [MOVE]: failure(409, 'ORDER_STALE'),
    })
    open()

    fireEvent.click(await step('Tasdiqlash'))
    yes()

    await waitFor(() => expect(screen.getByText('Bekor qilingan')).toBeInTheDocument())
    expect(screen.queryByRole('button', { name: 'Tasdiqlash' })).toBeNull()
    // The order it now shows offers nothing more, and the page still says why nothing happened.
    expect(screen.getByRole('alert')).toHaveTextContent(
      'Buyurtma shu orada o‘zgardi. Sahifa yangilandi — qaytadan ko‘ring.',
    )
    expect(calls.filter((call) => `${call.method} ${call.path}` === READ)).toHaveLength(2)
  })

  it.each([
    ['ORDER_STALE', 'Buyurtma shu orada o‘zgardi. Sahifa yangilandi — qaytadan ko‘ring.'],
    ['INVALID_TRANSITION', 'Buyurtma shu orada o‘zgardi. Sahifa yangilandi — qaytadan ko‘ring.'],
    ['ORDER_TERMINAL', 'Buyurtma yopilgan, uni o‘zgartirib bo‘lmaydi.'],
    ['ORDER_LIMIT', 'Bu buyurtmani boshqa o‘zgartirib bo‘lmaydi.'],
    ['ORDER_NOT_PREPARED', 'Avval har bir qatorni yig‘ilgan deb belgilang.'],
    ['STOCK_ACTIVATION_REQUIRED', 'Bu buyurtma ombor hisobi yoqilgandan keyingina yuritiladi.'],
    ['ORDER_BUSY', 'Buyurtma band. Birozdan keyin qayta urinib ko‘ring.'],
  ])('explains a refusal with %s and leaves the order to be tried again', async (code, text) => {
    // The order itself did not change, so the refusal stays on the screen.
    api({ [READ]: [200, { item: order() }], [MOVE]: failure(409, code) })
    open()

    fireEvent.click(await step('Tasdiqlash'))
    yes()

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(await step('Tasdiqlash')).toBeEnabled()
  })

  it('forgets a refusal once another change is begun', async () => {
    api({ [READ]: [200, { item: order() }], [MOVE]: failure(409, 'ORDER_BUSY') })
    open()
    fireEvent.click(await step('Tasdiqlash'))
    yes()
    await screen.findByRole('alert')

    fireEvent.click(await step('Buyurtmani bekor qilish'))

    await waitFor(() => expect(screen.queryByRole('alert')).toBeNull())
  })

  it('lets an employee read the order but not move it', async () => {
    api({ [READ]: [200, { item: order() }] })
    open(employee)

    expect(
      await screen.findByText('Buyurtma holatini faqat administrator o‘zgartiradi.'),
    ).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Tasdiqlash' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Buyurtmani bekor qilish' })).toBeNull()
  })

  it('does not move an order kept with stock records', async () => {
    api({ [READ]: [200, { item: order({ inventoryWorkflow: 'V5' }) }] })
    open()

    expect(
      await screen.findByText(
        'Bu buyurtma ombor hisobi bilan yuritiladi; uning holati bu yerda o‘zgartirilmaydi.',
      ),
    ).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Tasdiqlash' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Buyurtmani bekor qilish' })).toBeNull()
  })
})

describe('StaffOrderPage: correcting', () => {
  const sugar = line({
    position: 2,
    sku: 'SUGAR-1',
    nameUz: 'Shakar',
    quantity: 3,
    unitPriceUzs: '20000',
    lineTotalUzs: '60000',
  })
  const two = (patch: Record<string, unknown> = {}) =>
    order({ totalUzs: '360000', items: [line(), sugar], ...patch })
  const tea = () => within(screen.getByRole('group', { name: 'Qora choy · TEA-100' }))
  const shakar = () => within(screen.getByRole('group', { name: 'Shakar · SUGAR-1' }))
  const begin = async () => fireEvent.click(await step('Tuzatish'))
  const type = (field: HTMLElement, value: string) => fireEvent.change(field, { target: { value } })
  const because = (reason: string) => type(screen.getByLabelText('Tuzatish sababi'), reason)
  const save = () => screen.getByRole('button', { name: 'Tuzatishni saqlash' })

  it('opens the lines as they are, with nothing to save yet', async () => {
    api({
      [READ]: [
        200,
        {
          item: two({ items: [line({ fulfilledQuantity: 1, fulfillmentSource: 'BOTH' }), sugar] }),
        },
      ],
    })
    open()

    await begin()

    expect(tea().getByLabelText('Miqdor')).toHaveValue('2')
    expect(tea().getByLabelText('Yig‘ildi')).toHaveValue('1')
    expect(tea().getByLabelText('Qayerdan')).toHaveValue('BOTH')
    expect(shakar().getByLabelText('Miqdor')).toHaveValue('3')
    expect(shakar().getByLabelText('Yig‘ildi')).toHaveValue('0')
    expect(shakar().getByLabelText('Qayerdan')).toBeDisabled()
    expect(screen.getByText('Hali hech narsa o‘zgartirilmadi.')).toBeInTheDocument()
    expect(save()).toBeDisabled()
    // The steps wait until the correction is saved or put away.
    expect(screen.queryByRole('button', { name: 'Tasdiqlash' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Buyurtmani bekor qilish' })).toBeNull()
  })

  it('sends every line with the version shown and shows the order as corrected', async () => {
    const shown = two({ version: 4 })
    const corrected = {
      ...shown,
      version: 5,
      totalUzs: '210000',
      items: [line({ quantity: 1, lineTotalUzs: '150000' }), sugar],
    }
    const calls = api({
      [READ]: [
        [200, { item: shown }],
        [200, { item: corrected }],
      ],
      [CORRECT]: [200, { item: corrected }],
    })
    open()
    await begin()

    type(tea().getByLabelText('Miqdor'), '1')

    expect(screen.getByText(/360.000 → 210.000 so‘m/)).toBeInTheDocument()
    because('  Bir quti qolmagan  ')
    fireEvent.click(save())

    await waitFor(() => expect(changes(calls)).toHaveLength(1))
    expect(changes(calls)[0]).toEqual({
      method: 'POST',
      path: `/api/admin/orders/${ORDER}/corrections`,
      csrf: CSRF,
      body: {
        expectedVersion: 4,
        reason: 'Bir quti qolmagan',
        items: [
          { position: 1, quantity: 1, fulfilledQuantity: 0, fulfillmentSource: null },
          { position: 2, quantity: 3, fulfilledQuantity: 0, fulfillmentSource: null },
        ],
      },
    })
    // Put away once saved: the lines as they are now, and the steps again.
    expect(await step('Tasdiqlash')).toBeEnabled()
    expect(screen.queryByLabelText('Tuzatish sababi')).toBeNull()
    expect(document.body.textContent).toContain('1 × ')
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it.each([
    ['do‘kondan', 'STORE'],
    ['ombordan', 'WAREHOUSE'],
    ['do‘kon va ombordan', 'BOTH'],
  ])('marks everything gathered %s at once', async (button, source) => {
    const shown = two({ status: 'PREPARING' })
    const calls = api({
      [READ]: [200, { item: shown }],
      [CORRECT]: [200, { item: shown }],
    })
    open()
    await begin()

    fireEvent.click(
      within(screen.getByRole('group', { name: 'Hammasi yig‘ildi:' })).getByRole('button', {
        name: button,
      }),
    )

    expect(tea().getByLabelText('Yig‘ildi')).toHaveValue('2')
    expect(shakar().getByLabelText('Yig‘ildi')).toHaveValue('3')
    expect(shakar().getByLabelText('Qayerdan')).toHaveValue(source)
    because('Yig‘ildi')
    fireEvent.click(save())
    await waitFor(() => expect(changes(calls)).toHaveLength(1))
    expect((changes(calls)[0]?.body as { items: unknown }).items).toEqual([
      { position: 1, quantity: 2, fulfilledQuantity: 2, fulfillmentSource: source },
      { position: 2, quantity: 3, fulfilledQuantity: 3, fulfillmentSource: source },
    ])
  })

  it('takes a line out when none of it is left', async () => {
    const shown = two()
    const calls = api({ [READ]: [200, { item: shown }], [CORRECT]: [200, { item: shown }] })
    open()
    await begin()

    type(shakar().getByLabelText('Miqdor'), '0')

    expect(shakar().getByText('Bu qator buyurtmadan olib tashlanadi.')).toBeInTheDocument()
    expect(shakar().getByLabelText('Yig‘ildi')).toBeDisabled()
    expect(screen.getByText(/360.000 → 300.000 so‘m/)).toBeInTheDocument()
    because('Shakar yo‘q')
    fireEvent.click(save())
    await waitFor(() => expect(changes(calls)).toHaveLength(1))
    expect((changes(calls)[0]?.body as { items: unknown[] }).items[1]).toEqual({
      position: 2,
      quantity: 0,
      fulfilledQuantity: 0,
      fulfillmentSource: null,
    })
  })

  it('says what is wrong with a line and does not send it', async () => {
    const calls = api({ [READ]: [200, { item: two() }] })
    open()
    await begin()

    type(tea().getByLabelText('Miqdor'), 'ikki')
    expect(tea().getByText('Miqdor 0 yoki undan katta butun son bo‘lsin.')).toBeInTheDocument()
    expect(tea().getByLabelText('Miqdor')).toHaveAttribute('aria-invalid', 'true')
    expect(save()).toBeDisabled()

    type(tea().getByLabelText('Miqdor'), '2')
    type(tea().getByLabelText('Yig‘ildi'), '3')
    expect(
      tea().getByText('Yig‘ilgani 0 dan miqdorgacha bo‘lgan butun son bo‘lsin.'),
    ).toBeInTheDocument()
    expect(save()).toBeDisabled()

    type(tea().getByLabelText('Yig‘ildi'), '2')
    expect(tea().getByText('Qayerdan yig‘ilganini tanlang.')).toBeInTheDocument()
    expect(tea().getByLabelText('Qayerdan')).toHaveAttribute('aria-invalid', 'true')
    expect(save()).toBeDisabled()

    type(tea().getByLabelText('Qayerdan'), 'STORE')
    expect(tea().queryByText('Qayerdan yig‘ilganini tanlang.')).toBeNull()
    expect(save()).toBeEnabled()
    expect(changes(calls)).toHaveLength(0)
  })

  it('does not let an order be left without a line', async () => {
    const calls = api({ [READ]: [200, { item: two() }] })
    open()
    await begin()

    type(tea().getByLabelText('Miqdor'), '0')
    type(shakar().getByLabelText('Miqdor'), '0')

    expect(
      screen.getByText(
        'Buyurtmada kamida bitta qator qolishi kerak. Hech biri kerak bo‘lmasa, buyurtmani bekor qiling.',
      ),
    ).toBeInTheDocument()
    expect(save()).toBeDisabled()
    because('Hammasi yo‘q')
    fireEvent.submit(save().closest('form')!)
    expect(changes(calls)).toHaveLength(0)
  })

  it('keeps every remaining line of a ready order gathered', async () => {
    const full = { fulfilledQuantity: 2, fulfillmentSource: 'STORE' }
    api({
      [READ]: [
        200,
        {
          item: two({
            status: 'READY',
            items: [line(full), { ...sugar, fulfilledQuantity: 3, fulfillmentSource: 'STORE' }],
          }),
        },
      ],
    })
    open()
    await begin()

    type(tea().getByLabelText('Yig‘ildi'), '1')

    expect(
      tea().getByText('Tayyor buyurtmada qolgan har bir qator to‘liq yig‘ilgan bo‘lishi kerak.'),
    ).toBeInTheDocument()
    expect(save()).toBeDisabled()
  })

  it('is put away without a request, leaving the order as it was', async () => {
    const calls = api({ [READ]: [200, { item: two() }] })
    open()
    await begin()
    type(tea().getByLabelText('Miqdor'), '1')

    fireEvent.click(screen.getByRole('button', { name: 'Tuzatmasdan yopish' }))

    expect(await step('Tasdiqlash')).toBeEnabled()
    expect(changes(calls)).toHaveLength(0)
    // Opened again it starts from the order, not from what was typed.
    await begin()
    expect(tea().getByLabelText('Miqdor')).toHaveValue('2')
  })

  it('starts over from the order as it is now when someone else changed it meanwhile', async () => {
    const shown = two()
    const theirs = { ...shown, version: 2, items: [line({ quantity: 5 }), sugar] }
    api({
      [READ]: [
        [200, { item: shown }],
        [200, { item: theirs }],
      ],
      [CORRECT]: failure(409, 'ORDER_STALE'),
    })
    open()
    await begin()
    type(tea().getByLabelText('Miqdor'), '1')
    because('Kam')

    fireEvent.click(save())

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Buyurtma shu orada o‘zgardi. Sahifa yangilandi — qaytadan ko‘ring.',
    )
    await waitFor(() => expect(tea().getByLabelText('Miqdor')).toHaveValue('5'))
    expect(screen.getByLabelText('Tuzatish sababi')).toHaveValue('')
  })

  it.each([
    ['ORDER_BUSY', 409, 'Buyurtma band. Birozdan keyin qayta urinib ko‘ring.'],
    ['ORDER_UNCHANGED', 409, 'Hali hech narsa o‘zgartirilmadi.'],
    [
      'ORDER_ITEMS_CHANGED',
      409,
      'Buyurtma shu orada o‘zgardi. Sahifa yangilandi — qaytadan ko‘ring.',
    ],
    [
      'EMPTY_ORDER',
      409,
      'Buyurtmada kamida bitta qator qolishi kerak. Hech biri kerak bo‘lmasa, buyurtmani bekor qiling.',
    ],
    ['MONEY_OVERFLOW', 400, 'Buyurtma summasi juda katta. Miqdorni kamaytiring.'],
    ['ORDER_TERMINAL', 409, 'Buyurtma yopilgan, uni o‘zgartirib bo‘lmaydi.'],
  ])('explains a refusal with %s and keeps what was typed', async (code, status, text) => {
    api({ [READ]: [200, { item: two() }], [CORRECT]: failure(status, code) })
    open()
    await begin()
    type(tea().getByLabelText('Miqdor'), '1')
    because('Kam')

    fireEvent.click(save())

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(tea().getByLabelText('Miqdor')).toHaveValue('1')
    expect(screen.getByLabelText('Tuzatish sababi')).toHaveValue('Kam')
    await waitFor(() => expect(save()).toBeEnabled())
  })

  it('forgets a refused correction once a step is begun', async () => {
    api({ [READ]: [200, { item: two() }], [CORRECT]: failure(409, 'ORDER_BUSY') })
    open()
    await begin()
    type(tea().getByLabelText('Miqdor'), '1')
    because('Kam')
    fireEvent.click(save())
    await screen.findByRole('alert')
    await waitFor(() => expect(save()).toBeEnabled())
    fireEvent.click(screen.getByRole('button', { name: 'Tuzatmasdan yopish' }))

    fireEvent.click(await step('Tasdiqlash'))

    await waitFor(() => expect(screen.queryByRole('alert')).toBeNull())
  })

  it('sends nothing without a reason, or with spaces for one', async () => {
    const calls = api({ [READ]: [200, { item: two() }] })
    open()
    await begin()
    type(tea().getByLabelText('Miqdor'), '1')

    fireEvent.submit(save().closest('form')!)
    because('   ')
    fireEvent.submit(save().closest('form')!)
    // A request would leave a moment later, not at once.
    await new Promise((resolve) => setTimeout(resolve, 50))

    expect(screen.getByLabelText('Tuzatish sababi')).toBeInvalid()
    expect(changes(calls)).toHaveLength(0)
    expect(save()).toBeEnabled()
  })

  it('forgets a refused step once a correction is begun', async () => {
    api({ [READ]: [200, { item: two() }], [MOVE]: failure(409, 'ORDER_BUSY') })
    open()
    fireEvent.click(await step('Tasdiqlash'))
    yes()
    await screen.findByRole('alert')

    await begin()

    await waitFor(() => expect(screen.queryByRole('alert')).toBeNull())
  })

  it.each([
    ['an employee', employee, {}],
    ['a completed order', administrator, { status: 'COMPLETED' }],
    ['a cancelled order', administrator, { status: 'CANCELLED' }],
    ['an order kept with stock records', administrator, { inventoryWorkflow: 'V5' }],
  ])('is not offered to %s', async (_who, signedIn, patch) => {
    api({ [READ]: [200, { item: two(patch) }] })
    open(signedIn)

    expect(await screen.findByLabelText(NUMBER)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Tuzatish' })).toBeNull()
  })

  it('shows a correction in the history with what the order came to before and after', async () => {
    api({
      [READ]: [
        200,
        {
          item: order({
            events: [
              created,
              {
                id: '0e000000-0000-4000-8000-000000000007',
                action: 'ORDER_CORRECTED',
                fromStatus: 'NEW',
                toStatus: 'NEW',
                reason: 'Bir quti qolmagan',
                createdAt: '2026-12-15T15:00:00.000Z',
                actor: { id: administrator.id, role: 'ADMIN', label: 'Obo Admin' },
                details: { beforeTotalUzs: '450000', totalUzs: '300000' },
              },
            ],
          }),
        },
      ],
    })
    open()

    const entry = (await screen.findByText('Buyurtma tuzatildi')).closest('li')!
    expect(entry).toHaveTextContent('Obo Admin')
    expect(entry).toHaveTextContent('Bir quti qolmagan')
    expect(entry).toHaveTextContent(/Jami: 450.000 → 300.000 so‘m/)
  })
})

describe('StaffOrderPage: the money', () => {
  const MONEY = `GET /api/admin/finance/orders/${ORDER}`
  const money = (patch: Record<string, unknown> = {}) => ({
    item: {
      orderId: ORDER,
      number: NUMBER,
      status: 'DELIVERING',
      version: 5,
      currentRevision: 1,
      totalUzs: '300000',
      customerId: '3d8c88ec-d781-46d5-9f2b-bf171ea1a14e',
      customerVersion: 1,
      paidUzs: '0',
      remainingUzs: '300000',
      settlement: null,
      payments: [],
      ...patch,
    },
  })
  const asked = (calls: Call[], route: string) =>
    calls.filter((call) => `${call.method} ${call.path}` === route)

  it('shows the administrator what was paid for the order, between its lines and its next step', async () => {
    api({
      [READ]: [200, { item: order({ status: 'DELIVERING', version: 5, items: gathered }) }],
      [MONEY]: [200, money()],
    })
    open()

    expect(
      await screen.findByText('Hisob-kitob buyurtma yakunlangach yoziladi.'),
    ).toBeInTheDocument()
    expect(
      screen.getAllByRole('heading', { level: 2 }).map((heading) => heading.textContent),
    ).toEqual(['Tovarlar', 'To‘lov', 'Keyingi qadam', 'Tarix'])
  })

  it('reads the money again once the order is completed, and then offers to record it', async () => {
    const calls = api({
      [READ]: [
        [200, { item: order({ status: 'DELIVERING', version: 5, items: gathered }) }],
        [200, { item: order({ status: 'COMPLETED', version: 6, items: gathered }) }],
      ],
      [MOVE]: [200, { item: order({ status: 'COMPLETED', version: 6, items: gathered }) }],
      [MONEY]: [
        [200, money()],
        [200, money({ status: 'COMPLETED', version: 6 })],
      ],
    })
    open()

    await screen.findByText('Hisob-kitob buyurtma yakunlangach yoziladi.')
    expect(screen.queryByRole('heading', { name: 'Hisob-kitobni yozish' })).toBeNull()
    fireEvent.click(await step('Yakunlash'))
    yes()

    expect(await screen.findByRole('heading', { name: 'Hisob-kitobni yozish' })).toBeInTheDocument()
    expect(asked(calls, MONEY)).toHaveLength(2)
  })

  it('puts the money aside while the order is being corrected', async () => {
    api({ [READ]: [200, { item: order({ status: 'CONFIRMED' }) }], [MONEY]: [200, money()] })
    open()

    await screen.findByRole('heading', { name: 'To‘lov' })
    fireEvent.click(screen.getByRole('button', { name: 'Tuzatish' }))

    expect(screen.queryByRole('heading', { name: 'To‘lov' })).toBeNull()
  })

  it('shows an employee no money and asks the API for none', async () => {
    const calls = api({ [READ]: [200, { item: order() }] })
    open(employee)

    await screen.findByRole('heading', { name: 'Tarix' })
    expect(screen.queryByRole('heading', { name: 'To‘lov' })).toBeNull()
    expect(asked(calls, MONEY)).toEqual([])
    expect(calls).toHaveLength(1)
  })
})
