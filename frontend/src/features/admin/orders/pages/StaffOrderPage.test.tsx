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
    { pathname: `/admin/orders/${id}`, state } as unknown as string,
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
                action: 'ORDER_CORRECTED',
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
    expect(calls.filter((call) => call.method === 'GET')).toHaveLength(2)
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
