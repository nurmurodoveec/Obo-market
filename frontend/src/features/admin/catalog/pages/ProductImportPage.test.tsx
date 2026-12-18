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
  type Call,
} from '../../testing/workspace'
import type { Workspace } from '../../workspace'
import { ProductImportPage } from './ProductImportPage'

const PREVIEW = 'POST /api/admin/products/import/preview'
const APPLY = 'POST /api/admin/products/import/apply'
const TOKEN = 'p'.repeat(43)

const product = (nameUz: string | null, nameRu: string | null = '') => ({
  nameUz,
  nameRu,
  nameUzc: null,
  nameEn: null,
})
const changed = {
  row: 2,
  sku: 'WF-001',
  action: 'UPDATE',
  errors: [],
  product: { ...product('Vafli', 'Вафли'), sku: 'WF-001', expectedVersion: 4 },
}
const added = { row: 3, sku: 'CH-009', action: 'CREATE', errors: [], product: product('Batonchik') }
const ready = {
  previewToken: TOKEN,
  expiresAt: '2026-12-17T12:08:04.468Z',
  summary: { total: 2, created: 1, updated: 1, errors: 0 },
  rows: [changed, added],
}
const refused = {
  previewToken: null,
  expiresAt: null,
  summary: { total: 4, created: 1, updated: 1, errors: 2 },
  rows: [
    changed,
    added,
    {
      row: 5,
      sku: 'BAD 1',
      action: 'ERROR',
      errors: [
        { field: 'prices.retail.BOX', code: 'FORMULA', message: 'm' },
        { field: 'categoryId', code: 'INVALID_VALUE', message: 'm' },
        { field: 'prices.retail.BOX', code: 'INVALID_VALUE', message: 'm' },
      ],
    },
    {
      row: 7,
      sku: '',
      action: 'ERROR',
      errors: [{ field: 'row', code: 'COLUMN_COUNT', message: 'm' }],
    },
  ],
}

function open(signedIn = administrator, state?: unknown) {
  const workspace: Workspace = { session: sessionOf(signedIn) as Workspace['session'] }
  const router = show(
    [
      {
        path: '/admin',
        element: <Outlet context={workspace} />,
        children: [
          { index: true, element: <p>workspace home</p> },
          { path: 'products', element: <p>product list</p> },
          { path: 'products/import', element: <ProductImportPage /> },
        ],
      },
    ],
    '/admin/products/import',
  )
  if (state !== undefined) void router.navigate('/admin/products/import', { state, replace: true })
  return router
}
const csv = (name = 'narxlar.csv', content = 'sku,name_uz\nWF-001,Vafli\n') =>
  new File([content], name, { type: 'text/csv' })
/** Chooses a file with whichever picker the page is showing. */
const choose = (file: File) => {
  const input = document.querySelector<HTMLInputElement>('input[type=file]')
  if (!input) throw new Error('no file picker on the page')
  fireEvent.change(input, { target: { files: [file] } })
}
const posts = (calls: Call[]) => calls.filter((call) => call.method === 'POST')

afterEach(() => vi.unstubAllGlobals())

describe('ProductImportPage — choosing a file', () => {
  it('offers the template and a picker for the two kinds of file, and asks the API nothing', () => {
    const calls = api({})
    open()

    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent(
      'Mahsulotlarni import qilish',
    )
    const template = screen.getByRole('link', { name: 'Andozani yuklab olish (CSV)' })
    expect(template).toHaveAttribute('href', '/api/admin/products/import/template')
    expect(template).toHaveAttribute('download')
    const picker = screen.getByLabelText('Fayl tanlash')
    expect(picker).toHaveAttribute('type', 'file')
    expect(picker).toHaveAttribute('accept', '.csv,.xlsx')
    expect(screen.getByRole('link', { name: 'Mahsulotlar' })).toHaveAttribute(
      'href',
      '/admin/products',
    )
    expect(screen.queryByRole('alert')).toBeNull()
    expect(calls).toHaveLength(0)
  })

  it('leads back to the list as it was left', async () => {
    api({})
    open(administrator, { from: '?active=true&page=2' })

    await waitFor(() =>
      expect(screen.getByRole('link', { name: 'Mahsulotlar' })).toHaveAttribute(
        'href',
        '/admin/products?active=true&page=2',
      ),
    )
  })

  it('refuses in the browser what the API would refuse anyway, without sending it', async () => {
    const calls = api({})
    open()

    choose(new File(['hello'], 'notes.txt'))
    expect(screen.getByRole('alert')).toHaveTextContent('Faqat .csv yoki .xlsx fayl tanlang.')

    choose(new File([], 'empty.csv'))
    expect(screen.getByRole('alert')).toHaveTextContent('Fayl bo‘sh yoki 5 MB dan katta.')

    choose(new File(['hello'], 'notes.txt'))
    const large = csv('large.xlsx')
    Object.defineProperty(large, 'size', { value: 5 * 1024 * 1024 + 1 })
    choose(large)
    expect(screen.getByRole('alert')).toHaveTextContent('Fayl bo‘sh yoki 5 MB dan katta.')

    // Reading a file takes a moment: give a request that should not exist the time to appear.
    await new Promise((resolve) => setTimeout(resolve, 50))
    expect(calls).toHaveLength(0)
    expect(screen.queryByRole('heading', { name: 'Ko‘rik' })).toBeNull()
  })

  it('takes a file of exactly five mebibytes', async () => {
    const calls = api({ [PREVIEW]: [200, ready] })
    open()

    const largest = csv('largest.csv')
    Object.defineProperty(largest, 'size', { value: 5 * 1024 * 1024 })
    choose(largest)

    expect(await screen.findByRole('heading', { name: 'Ko‘rik' })).toBeInTheDocument()
    expect(posts(calls)).toHaveLength(1)
  })

  it('says so when the device cannot read the file', async () => {
    const calls = api({})
    vi.stubGlobal(
      'FileReader',
      class {
        onerror: (() => void) | null = null
        error = new Error('gone')
        readAsDataURL() {
          queueMicrotask(() => this.onerror?.())
        }
      },
    )
    open()

    choose(csv())

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Faylni o‘qib bo‘lmadi. Qayta tanlang.',
    )
    expect(calls).toHaveLength(0)
  })

  it('sends the content and its kind, never the name the file has on the device', async () => {
    const calls = api({ [PREVIEW]: [200, ready] })
    open()

    choose(csv('Narxlar — yanvar (maxfiy).CSV', 'sku\nWF-001\n'))
    await screen.findByRole('heading', { name: 'Ko‘rik' })

    expect(posts(calls)).toEqual([
      {
        method: 'POST',
        path: '/api/admin/products/import/preview',
        body: { filename: 'import.csv', contentBase64: btoa('sku\nWF-001\n') },
        csrf: CSRF,
      },
    ])
    // The name is shown to the person who chose the file, and goes nowhere else.
    expect(screen.getByText('Fayl: Narxlar — yanvar (maxfiy).CSV')).toBeInTheDocument()

    choose(new File(['PK'], 'jadval.xlsx'))
    await waitFor(() => expect(posts(calls)).toHaveLength(2))
    expect(posts(calls)[1]?.body).toEqual({ filename: 'import.xlsx', contentBase64: btoa('PK') })
  })

  it('says it is checking, and takes no second file meanwhile', async () => {
    api({})
    let finish: (response: Response) => void = () => undefined
    const sent = vi.fn<typeof fetch>(() => new Promise<Response>((resolve) => (finish = resolve)))
    vi.stubGlobal('fetch', sent)
    open()

    choose(csv())

    const picker = await screen.findByLabelText('Tekshirilmoqda…')
    expect(picker).toBeDisabled()
    // The page says so from the moment the file is being read; the answer can only be given
    // once the question has been sent.
    await waitFor(() => expect(sent).toHaveBeenCalledTimes(1))
    finish(new Response(JSON.stringify(ready), { status: 200 }))
    expect(await screen.findByRole('heading', { name: 'Ko‘rik' })).toBeInTheDocument()
    expect(screen.getByLabelText('Boshqa fayl tanlash')).toBeEnabled()
  })

  it.each([
    ['INVALID_IMPORT_FILE', 400, /Ustunlar andozadagidek bo‘lsin/],
    ['INVALID_UPLOAD', 400, 'Fayl buzilgan yoki juda katta.'],
    ['REQUEST_TOO_LARGE', 413, 'Fayl buzilgan yoki juda katta.'],
    ['FORBIDDEN', 403, 'Bu bo‘lim faqat administrator uchun.'],
  ])('says why the API would not review the file (%s)', async (code, status, words) => {
    api({ [PREVIEW]: failure(status, code) })
    open()

    choose(csv())

    expect(await screen.findByRole('alert')).toHaveTextContent(words)
    // Still at the first step, with the picker ready for a corrected file.
    expect(screen.getByLabelText('Fayl tanlash')).toBeEnabled()
    expect(screen.queryByRole('button', { name: 'Faylni qayta tekshirish' })).toBeNull()
  })

  it('sends the file again by itself when the API was only busy', async () => {
    const calls = api({ [PREVIEW]: [failure(429, 'IMPORT_BUSY'), [200, ready]] })
    open()

    choose(csv())

    expect(
      await screen.findByRole('heading', { name: 'Ko‘rik' }, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(posts(calls)).toHaveLength(2)
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('asks the API nothing for an employee and sends them home', async () => {
    const calls = api({})
    open(employee)

    expect(await screen.findByText('workspace home')).toBeInTheDocument()
    expect(calls).toHaveLength(0)
  })
})

describe('ProductImportPage — the review', () => {
  it('shows what a good file would do, row by row, and until when it can be saved', async () => {
    api({ [PREVIEW]: [200, ready] })
    open()

    choose(csv())
    await screen.findByRole('heading', { name: 'Ko‘rik' })

    const numbers = [...document.querySelectorAll('dl div')].map((line) => [
      line.querySelector('dt')?.textContent,
      line.querySelector('dd')?.textContent,
      line.getAttribute('data-bad'),
    ])
    expect(numbers).toEqual([
      ['Yangi mahsulotlar', '1', 'false'],
      ['O‘zgaradigan mahsulotlar', '1', 'false'],
      ['Xato qatorlar', '0', 'false'],
    ])
    // 12:08 UTC is 17:08 by the shop's clock.
    expect(
      screen.getByText(
        'Hamma qator to‘g‘ri. Hali hech narsa saqlanmadi. Ko‘rik 17:08 gacha amal qiladi.',
      ),
    ).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Nima saqlanadi' })).toBeInTheDocument()
    expect(screen.getAllByRole('listitem').map((row) => row.textContent)).toEqual([
      '2-qatorWF-001O‘zgaradiVafli',
      '3-qatorCH-009YangiBatonchik',
    ])
    expect(screen.getByText('Yangi')).toHaveAttribute('data-kind', 'accent')
    expect(screen.getByText('O‘zgaradi')).not.toHaveAttribute('data-kind')
    expect(screen.getByRole('button', { name: '2 ta mahsulotni saqlash' })).toBeEnabled()
    // Another file can still be chosen instead.
    expect(screen.getByLabelText('Boshqa fayl tanlash')).toBeEnabled()
    // The first step has made way for the review.
    expect(screen.queryByRole('link', { name: 'Andozani yuklab olish (CSV)' })).toBeNull()
  })

  it('names a product in the reader’s language when the file has it, or else in Uzbek', async () => {
    api({ [PREVIEW]: [200, ready] })
    open()
    fireEvent.change(screen.getByLabelText('Fayl tanlash'), { target: { files: [csv()] } })
    await screen.findByRole('heading', { name: 'Ko‘rik' })

    const names = () => screen.getAllByRole('listitem').map((row) => row.lastChild?.textContent)
    expect(names()).toEqual(['Vafli', 'Batonchik'])
  })

  it('offers nothing to save when a row is refused, and says what to correct where', async () => {
    api({ [PREVIEW]: [200, refused] })
    open()

    choose(csv())
    await screen.findByRole('heading', { name: 'Ko‘rik' })

    expect(
      screen.getByText(
        'Xato qatorlar bor, shuning uchun hech narsa saqlanmaydi. Faylni tuzatib, qayta tanlang.',
      ),
    ).toBeInTheDocument()
    expect(document.querySelector('dl div[data-bad="true"] dd')).toHaveTextContent('2')
    expect(screen.queryByRole('button', { name: /saqlash/ })).toBeNull()
    expect(screen.queryByText(/gacha amal qiladi/)).toBeNull()

    // Only the rows that must be corrected, each with the line it has in the file.
    const list = screen.getByRole('heading', { name: 'Tuzatish kerak' }).nextElementSibling
    const rows = [...(list?.children ?? [])] as HTMLElement[]
    expect(rows.map((row) => row.querySelector('b')?.textContent)).toEqual(['5-qator', '7-qator'])
    expect(within(rows[0]!).getByText('BAD 1')).toBeInTheDocument()
    // The column as the file names it, then what is wrong; a formula is not complained of twice.
    expect(
      within(rows[0]!)
        .getAllByRole('listitem')
        .map((said) => said.textContent),
    ).toEqual([
      'retail_box_price_uzs: formulaga o‘xshash qiymat (=, + yoki @ bilan boshlanadi)',
      'category_id: qiymat noto‘g‘ri yoki bo‘sh',
    ])
    expect([...rows[0]!.querySelectorAll('code')].map((column) => column.textContent)).toEqual([
      'retail_box_price_uzs',
      'category_id',
    ])
    expect(within(rows[1]!).getByRole('listitem')).toHaveTextContent(
      'butun qator: ustunlar soni andozadagidan boshqa',
    )
    expect(rows[1]!.querySelector('code')).toBeNull()
    expect(screen.queryByText('Vafli')).toBeNull()
    // Choosing the corrected file is now the one thing to do.
    expect(screen.getByLabelText('Boshqa fayl tanlash')).toBeEnabled()
  })

  it('shows a long review fifty rows at a time', async () => {
    const rows = Array.from({ length: 120 }, (_, index) => ({
      ...added,
      row: index + 2,
      sku: `CH-${index}`,
    }))
    api({
      [PREVIEW]: [
        200,
        { ...ready, summary: { total: 120, created: 120, updated: 0, errors: 0 }, rows },
      ],
    })
    open()

    choose(csv())
    await screen.findByRole('heading', { name: 'Ko‘rik' })

    expect(screen.getAllByRole('listitem')).toHaveLength(50)
    // Saving is for all of them, shown or not.
    expect(screen.getByRole('button', { name: '120 ta mahsulotni saqlash' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Yana 50 ta qatorni ko‘rsatish' }))
    expect(screen.getAllByRole('listitem')).toHaveLength(100)
    fireEvent.click(screen.getByRole('button', { name: 'Yana 20 ta qatorni ko‘rsatish' }))
    expect(screen.getAllByRole('listitem')).toHaveLength(120)
    expect(screen.queryByRole('button', { name: /qatorni ko‘rsatish/ })).toBeNull()

    // A new file starts again from its first fifty.
    choose(csv('again.csv'))
    await waitFor(() => expect(screen.getAllByRole('listitem')).toHaveLength(50))
  })

  it('lets the same file be chosen again once it has been corrected', async () => {
    api({ [PREVIEW]: [200, refused] })
    open()
    const input = screen.getByLabelText<HTMLInputElement>('Fayl tanlash')
    const emptied = vi.spyOn(input, 'value', 'set')

    choose(csv())
    await screen.findByRole('heading', { name: 'Tuzatish kerak' })

    // a browser says nothing when the file it already holds is picked once more
    expect(emptied).toHaveBeenCalledWith('')
  })

  it('lets go of a review when a file that cannot be sent is chosen instead', async () => {
    const calls = api({ [PREVIEW]: [200, ready] })
    open()

    choose(csv())
    await screen.findByRole('heading', { name: 'Ko‘rik' })
    choose(new File(['hello'], 'notes.txt'))

    // The page is about the new file now, and says what is wrong with it.
    expect(screen.getByRole('alert')).toHaveTextContent('Faqat .csv yoki .xlsx fayl tanlang.')
    expect(screen.queryByRole('heading', { name: 'Ko‘rik' })).toBeNull()
    expect(screen.queryByRole('button', { name: /saqlash/ })).toBeNull()
    expect(posts(calls)).toHaveLength(1)
  })

  it('replaces the review when another file is chosen', async () => {
    api({
      [PREVIEW]: [
        [200, refused],
        [200, ready],
      ],
    })
    open()

    choose(csv('bad.csv'))
    await screen.findByRole('heading', { name: 'Tuzatish kerak' })
    choose(csv('good.csv'))

    expect(await screen.findByRole('heading', { name: 'Nima saqlanadi' })).toBeInTheDocument()
    expect(screen.getByText('Fayl: good.csv')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Tuzatish kerak' })).toBeNull()
  })
})

describe('ProductImportPage — saving', () => {
  it('saves exactly the review it showed, and says what was done', async () => {
    const calls = api({
      [PREVIEW]: [200, ready],
      [APPLY]: [200, { created: 1, updated: 1, total: 2 }],
    })
    open()

    choose(csv())
    fireEvent.click(await screen.findByRole('button', { name: '2 ta mahsulotni saqlash' }))

    expect(await screen.findByRole('status')).toHaveTextContent(
      'Import qilindi. Yangi: 1, o‘zgardi: 1.',
    )
    expect(posts(calls)[1]).toEqual({
      method: 'POST',
      path: '/api/admin/products/import/apply',
      body: { previewToken: TOKEN },
      csrf: CSRF,
    })
    expect(screen.queryByRole('button', { name: /saqlash/ })).toBeNull()
    const toList = screen.getAllByRole('link', { name: 'Mahsulotlar' })
    expect(toList).toHaveLength(2)
    for (const link of toList) expect(link).toHaveAttribute('href', '/admin/products')

    fireEvent.click(screen.getByRole('button', { name: 'Yana fayl import qilish' }))
    expect(await screen.findByLabelText('Fayl tanlash')).toBeEnabled()
    expect(screen.queryByRole('status')).toBeNull()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('cannot be asked to save twice while the first is on its way', async () => {
    api({ [PREVIEW]: [200, ready] })
    const answered = fetch
    let finish: (response: Response) => void = () => undefined
    const pending = vi.fn<typeof fetch>((input, init) =>
      String(input).endsWith('/apply')
        ? new Promise<Response>((resolve) => (finish = resolve))
        : answered(input, init),
    )
    vi.stubGlobal('fetch', pending)
    open()

    choose(csv())
    const save = await screen.findByRole('button', { name: '2 ta mahsulotni saqlash' })
    fireEvent.click(save)

    await waitFor(() => expect(save).toBeDisabled())
    expect(save).toHaveTextContent('Kutib turing…')
    finish(new Response(JSON.stringify({ created: 1, updated: 1, total: 2 }), { status: 200 }))
    expect(await screen.findByRole('status')).toBeInTheDocument()
  })

  it.each([
    ['IMPORT_EXPIRED', 409, 'Ko‘rik muddati o‘tdi. Faylni qayta tekshiring.'],
    [
      'IMPORT_CONFLICT',
      409,
      'Ko‘rikdan keyin mahsulotlar o‘zgargan. Hech narsa saqlanmadi; faylni qayta tekshiring.',
    ],
    ['NOT_FOUND', 404, 'Bu ko‘rik endi yaroqsiz. Faylni qayta tekshiring.'],
    ['INVALID_IMPORT', 400, 'Bu ko‘rik endi yaroqsiz. Faylni qayta tekshiring.'],
  ])(
    'drops a review that can no longer be saved (%s) and reviews the same file again on request',
    async (code, status, words) => {
      const calls = api({ [PREVIEW]: [200, ready], [APPLY]: failure(status, code) })
      open()

      choose(csv('narxlar.csv', 'sku\nWF-001\n'))
      fireEvent.click(await screen.findByRole('button', { name: '2 ta mahsulotni saqlash' }))

      expect(await screen.findByRole('alert')).toHaveTextContent(words)
      expect(screen.queryByRole('heading', { name: 'Ko‘rik' })).toBeNull()
      expect(screen.queryByRole('button', { name: /saqlash/ })).toBeNull()
      // The file is still held: one tap reviews it again, or another can be chosen.
      expect(screen.getByLabelText('Boshqa fayl tanlash')).toBeEnabled()
      fireEvent.click(screen.getByRole('button', { name: 'Faylni qayta tekshirish' }))

      expect(await screen.findByRole('heading', { name: 'Ko‘rik' })).toBeInTheDocument()
      expect(screen.queryByRole('alert')).toBeNull()
      const sent = posts(calls).filter((call) => call.path.endsWith('/preview'))
      expect(sent).toHaveLength(2)
      expect(sent[1]?.body).toEqual({
        filename: 'import.csv',
        contentBase64: btoa('sku\nWF-001\n'),
      })
    },
  )

  it('keeps the review when the API could not answer, so that saving can be tried again', async () => {
    const calls = api({
      [PREVIEW]: [200, ready],
      [APPLY]: [failure(500, 'INTERNAL_ERROR'), [200, { created: 1, updated: 1, total: 2 }]],
    })
    open()

    choose(csv())
    fireEvent.click(await screen.findByRole('button', { name: '2 ta mahsulotni saqlash' }))

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Ko‘rik' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Faylni qayta tekshirish' })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: '2 ta mahsulotni saqlash' }))

    expect(await screen.findByRole('status')).toHaveTextContent('Import qilindi.')
    // The same token both times: the API answers a repeat with what was done the first time.
    expect(
      posts(calls)
        .slice(1)
        .map((call) => call.body),
    ).toEqual([{ previewToken: TOKEN }, { previewToken: TOKEN }])
  })

  it('forgets a refusal once another file is chosen', async () => {
    api({ [PREVIEW]: [200, ready], [APPLY]: failure(409, 'IMPORT_EXPIRED') })
    open()

    choose(csv())
    fireEvent.click(await screen.findByRole('button', { name: '2 ta mahsulotni saqlash' }))
    await screen.findByRole('button', { name: 'Faylni qayta tekshirish' })
    choose(new File(['hello'], 'notes.txt'))

    expect(screen.getByRole('alert')).toHaveTextContent('Faqat .csv yoki .xlsx fayl tanlang.')
    // The file that was held is let go with its review.
    expect(screen.queryByRole('button', { name: 'Faylni qayta tekshirish' })).toBeNull()
    expect(screen.getByLabelText('Fayl tanlash')).toBeEnabled()
  })
})
