import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { AppLayout } from '@/app/layout/AppLayout'
import { I18nProvider } from '@/shared/i18n/I18nProvider'
import { ThemeProvider } from '@/shared/theme/ThemeProvider'
import { AccountPage } from './AccountPage'
import { PasswordPage } from './PasswordPage'

const user = {
  id: '5c000000-0000-4000-8000-000000000001',
  role: 'CUSTOMER',
  login: null,
  phone: '+998901234567',
  enabled: true,
  mustChangePassword: false,
  employeeId: null,
  customerId: '3d8c88ec-d781-46d5-9f2b-bf171ea1a14e',
  displayName: 'Aziz Karimov',
  wholesaleApproved: false,
}
const session = (patch: Record<string, unknown> = {}, csrfToken = 'c'.repeat(43)) => ({
  user: { ...user, ...patch },
  csrfToken,
  expiresAt: '2026-12-15T20:28:23.706Z',
})
const order = (n: number) => ({
  id: `5b000000-0000-4000-8000-00000000000${n}`,
  number: `OBO-5B00000000004000800000000000000${n}`,
  totalUzs: String(190000 * n),
  currency: 'UZS',
  deliveryMethod: 'STORE',
  status: 'NEW',
  createdAt: `2026-12-1${n}T13:55:08.629Z`,
  origin: 'CUSTOMER',
})

type Answer = readonly [status: number, body: unknown]
const refused = (status: number, code: string): Answer => [status, { error: { code } }]

interface Sent {
  path: string
  body: unknown
  csrf: string | undefined
}

/** Answers by path; a function answers each call in turn. `sent` records the changes requested. */
function show(path: string, answers: Record<string, Answer | (() => Answer)>) {
  const sent: Sent[] = []
  const asked: string[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof fetch>((input, init) => {
      const url = String(input)
      asked.push(url)
      if (init?.method === 'POST') {
        const headers = (init.headers ?? {}) as Record<string, string>
        sent.push({ path: url, body: JSON.parse(String(init.body)), csrf: headers['x-csrf-token'] })
      }
      const found = answers[url] ?? refused(404, 'NOT_FOUND')
      const [status, body] = typeof found === 'function' ? found() : found
      return Promise.resolve(new Response(JSON.stringify(body), { status }))
    }),
  )
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <ThemeProvider>
        <I18nProvider>
          <MemoryRouter initialEntries={[path]}>
            <Routes>
              <Route element={<AppLayout />}>
                <Route path="/account" element={<AccountPage />} />
                <Route path="/account/password" element={<PasswordPage />} />
                <Route path="/catalog" element={<p>catalog page</p>} />
              </Route>
              <Route path="/login" element={<p>login page</p>} />
            </Routes>
          </MemoryRouter>
        </I18nProvider>
      </ThemeProvider>
    </QueryClientProvider>,
  )
  return { sent, asked }
}

const fill = (label: RegExp, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } })
const CURRENT = /жорий парол|joriy parol|текущий пароль|current password/i
const NEW = /янги парол|yangi parol|новый пароль|new password/i
const save = () =>
  fireEvent.click(screen.getByRole('button', { name: /сақлаш|saqlash|сохранить|save/i }))

afterEach(() => vi.unstubAllGlobals())

describe('AccountPage', () => {
  it('shows the account as the shop has it now and the latest orders', async () => {
    const { asked } = show('/account', {
      '/api/auth/session': [200, session()],
      // Approved for wholesale since this session began.
      '/api/account/profile': [200, { user: { ...user, wholesaleApproved: true } }],
      '/api/account/orders?page=1&limit=3': [
        200,
        { items: [order(3), order(1)], pagination: { page: 1, limit: 3, total: 2, totalPages: 1 } },
      ],
    })

    expect(await screen.findByText('+998901234567')).toBeInTheDocument()
    expect(
      await screen.findByText(/тасдиқланган|tasdiqlangan|подтверждены|approved/i),
    ).toBeInTheDocument()
    expect(await screen.findAllByRole('link', { name: /OBO-/ })).toHaveLength(2)
    expect(asked).toContain('/api/account/orders?page=1&limit=3')
    expect(
      screen
        .getAllByRole('link')
        .map((link) => link.getAttribute('href'))
        .filter((href) => href?.startsWith('/account')),
    ).toEqual(expect.arrayContaining(['/account', '/account/password', '/account/orders']))
  })

  it('asks a guest to sign in', async () => {
    const { asked } = show('/account', { '/api/auth/session': refused(401, 'UNAUTHENTICATED') })

    expect(
      (await screen.findAllByRole('link', { name: /кириш|kirish|войти|sign in/i }))[0],
    ).toHaveAttribute('href', '/login')
    expect(asked).not.toContain('/api/account/profile')
  })
})

describe('PasswordPage', () => {
  it('changes the password with the session’s token and returns to the account', async () => {
    const { sent } = show('/account/password', {
      '/api/auth/session': [200, session()],
      '/api/auth/change-password': [200, session({}, 'n'.repeat(43))],
      '/api/account/profile': [200, { user }],
    })
    await screen.findByLabelText(CURRENT)

    fill(CURRENT, 'samarqand-non-2026')
    fill(NEW, 'buxoro-somsa-2027')
    save()

    expect(
      await screen.findByText(/парол янгиланди|parol yangilandi|пароль обновлён|password updated/i),
    ).toBeInTheDocument()
    expect(sent).toEqual([
      {
        path: '/api/auth/change-password',
        body: { currentPassword: 'samarqand-non-2026', newPassword: 'buxoro-somsa-2027' },
        csrf: 'c'.repeat(43),
      },
    ])
  })

  it.each([
    [
      'INVALID_CREDENTIALS',
      401,
      /жорий парол нотўғри|joriy parol noto|текущий пароль указан неверно|current password is incorrect/i,
    ],
    ['BLOCKED_CUSTOMER_PASSWORD', 400, /оддий|oddiy|простой|common|uncommon|кенг/i],
    ['RATE_LIMITED', 429, /уринишлар|urinishlar|попыток|attempts/i],
  ])('explains a refusal with %s and stays on the form', async (code, status, text) => {
    show('/account/password', {
      '/api/auth/session': [200, session()],
      '/api/auth/change-password': refused(status, code),
    })
    await screen.findByLabelText(CURRENT)

    fill(CURRENT, 'samarqand-non-2026')
    fill(NEW, 'qwerty123')
    save()

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(screen.getByLabelText(NEW)).toBeInTheDocument()
  })

  it('does not send a new password that equals the current one', async () => {
    const { sent } = show('/account/password', { '/api/auth/session': [200, session()] })
    await screen.findByLabelText(CURRENT)

    fill(CURRENT, 'samarqand-non-2026')
    fill(NEW, 'samarqand-non-2026')
    save()

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(sent).toEqual([])
  })

  it('sends a guest to sign in', async () => {
    show('/account/password', { '/api/auth/session': refused(401, 'UNAUTHENTICATED') })

    expect(await screen.findByText('login page')).toBeInTheDocument()
  })
})

describe('a customer with a temporary password', () => {
  it('is taken to the password page from anywhere, and let in once it is changed', async () => {
    let current = session({ mustChangePassword: true })
    show('/catalog', {
      '/api/auth/session': () => [200, current],
      '/api/auth/change-password': () => {
        current = session({}, 'n'.repeat(43))
        return [200, current]
      },
      '/api/account/profile': [200, { user }],
    })

    expect(await screen.findByLabelText(CURRENT)).toBeInTheDocument()
    expect(screen.queryByText('catalog page')).not.toBeInTheDocument()
    expect(screen.getByText(/вақтинчалик|vaqtinchalik|временным|temporary/i)).toBeInTheDocument()

    fill(CURRENT, 'Vaqtinchalik-123')
    fill(NEW, 'buxoro-somsa-2027')
    save()

    await waitFor(() => expect(screen.queryByLabelText(CURRENT)).not.toBeInTheDocument())
    expect(await screen.findByText('+998901234567')).toBeInTheDocument()
  })
})
