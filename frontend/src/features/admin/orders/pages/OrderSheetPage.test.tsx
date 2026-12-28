import { fireEvent, screen, within } from '@testing-library/react'
import { Outlet } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { administrator, api, failure, sessionOf, show } from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { line, NUMBER, order, ORDER } from '../testing'
import { OrderSheetPage } from './OrderSheetPage'

const SHEET = `GET /api/admin/orders/${ORDER}/print`

function open() {
  const workspace: Workspace = { session: sessionOf(administrator) as Workspace['session'] }
  return show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { path: 'orders/:id', element: <p>the order</p> },
          { path: 'orders/:id/print', element: <OrderSheetPage /> },
        ],
      },
    ],
    `/admin/orders/${ORDER}/print`,
  )
}

afterEach(() => {
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

describe('OrderSheetPage', () => {
  it('lays the order out for gathering and prints it when asked', async () => {
    const print = vi.spyOn(window, 'print').mockImplementation(() => undefined)
    const calls = api({
      [SHEET]: [
        200,
        {
          item: order({
            status: 'PREPARING',
            deliveryMethod: 'DRIVER',
            fulfillment: {
              contactName: 'Aziz',
              contactPhone: '+998901234567',
              carNumber: '01A123BC',
              deliveryAddress: 'Chilonzor 5',
              deliveryDetails: null,
              note: 'Ertalab',
            },
            items: [
              line({ fulfilledQuantity: 2, fulfillmentSource: 'BOTH' }),
              line({ position: 2, sku: 'SUGAR-1', nameUz: 'Shakar', quantity: 1, unit: 'PIECE' }),
            ],
          }),
        },
      ],
    })
    open()

    const sheet = await screen.findByRole('article')
    expect(within(sheet).getByRole('heading', { level: 1 })).toHaveTextContent(
      `Yig‘ish varaqasi · ${NUMBER}`,
    )
    expect(sheet).toHaveTextContent('MijozAziz Karimov · +998901234567')
    expect(sheet).toHaveTextContent('Olish usuliHaydovchi orqali yetkazish · Chilonzor 5, 01A123BC')
    expect(sheet).toHaveTextContent('Buyurtma izohiErtalab')
    const rows = within(sheet).getAllByRole('row')
    expect(rows.map((row) => [...row.children].map((cell) => cell.textContent))).toEqual([
      ['#', 'Tovar / SKU', 'Miqdor', 'Narx', 'Jami', 'Qayerdan'],
      ['1', 'Qora choyTEA-100', '2 quti', '150 000 so‘m', '300 000 so‘m', 'do‘kon va ombordan'],
      ['2', 'ShakarSUGAR-1', '1 dona', '150 000 so‘m', '300 000 so‘m', ''],
      ['Jami', '300 000 so‘m', ''],
    ])
    expect(sheet).toHaveTextContent('Topshirdi')
    expect(sheet).toHaveTextContent('Qabul qildi')
    expect(screen.getByRole('link', { name: 'Buyurtma' })).toHaveAttribute(
      'href',
      `/admin/orders/${ORDER}`,
    )

    fireEvent.click(screen.getByRole('button', { name: 'Chop etish' }))

    expect(print).toHaveBeenCalledTimes(1)
    // Reading and printing a sheet changes nothing.
    expect(calls.map((call) => `${call.method} ${call.path}`)).toEqual([SHEET])
  })

  it.each([
    [409, 'ORDER_NOT_CONFIRMED', 'Varaqa faqat tasdiqlangan buyurtma uchun chiqadi.'],
    [404, 'NOT_FOUND', 'Buyurtma topilmadi.'],
    [403, 'FORBIDDEN', 'Buyurtmalarni ko‘rishga ruxsatingiz yo‘q.'],
  ])('explains a refusal with %s %s and offers nothing to print', async (status, code, text) => {
    api({ [SHEET]: failure(status, code) })
    open()

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(screen.queryByRole('button', { name: 'Chop etish' })).toBeNull()
    expect(screen.queryByRole('article')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Qayta urinish' })).toBeNull()
  })

  it('offers to try again when the sheet could not be read', async () => {
    api({ [SHEET]: [failure(500, 'INTERNAL'), [200, { item: order({ status: 'READY' }) }]] })
    open()

    fireEvent.click(await screen.findByRole('button', { name: 'Qayta urinish' }))

    expect(await screen.findByRole('article')).toBeInTheDocument()
  })
})
