import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { I18nProvider } from '@/shared/i18n/I18nProvider'
import { LoginPage } from './LoginPage'

const session = {
  user: {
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
  },
  csrfToken: 'c'.repeat(43),
  expiresAt: '2026-12-15T20:28:23.706Z',
}
const guest = [401, { error: { code: 'UNAUTHENTICATED', message: '', requestId: '' } }] as const

function renderLogin(...answers: Array<readonly [status: number, body: unknown]>) {
  const fetchMock = vi.fn<typeof fetch>()
  for (const [status, body] of answers) {
    fetchMock.mockResolvedValueOnce(new Response(JSON.stringify(body), { status }))
  }
  vi.stubGlobal('fetch', fetchMock)
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <I18nProvider>
        <MemoryRouter initialEntries={['/login']}>
          <Routes>
            <Route path="/login" element={<LoginPage />} />
            <Route path="/" element={<p>home page</p>} />
          </Routes>
        </MemoryRouter>
      </I18nProvider>
    </QueryClientProvider>,
  )
  return fetchMock
}

function fillAndSubmit() {
  fireEvent.change(screen.getByLabelText(/телефон|telefon|phone/i), {
    target: { value: '90 123 45 67' },
  })
  fireEvent.change(screen.getByLabelText(/парол|parol|password/i), {
    target: { value: 'samarqand-non-2026' },
  })
  fireEvent.submit(screen.getByRole('button').closest('form')!)
}

afterEach(() => vi.unstubAllGlobals())

describe('LoginPage', () => {
  it('signs a customer in and goes to the home page', async () => {
    const fetchMock = renderLogin(guest, [200, session])

    fillAndSubmit()

    expect(await screen.findByText('home page')).toBeInTheDocument()
    const request = fetchMock.mock.calls.find(([path]) => path === '/api/auth/login')?.[1]
    expect(JSON.parse(String(request?.body))).toEqual({
      role: 'CUSTOMER',
      identifier: '90 123 45 67',
      password: 'samarqand-non-2026',
    })
  })

  it('shows what went wrong and stays on the page', async () => {
    renderLogin(guest, [
      401,
      { error: { code: 'INVALID_CREDENTIALS', message: '', requestId: '' } },
    ])

    fillAndSubmit()

    expect(await screen.findByRole('alert')).not.toBeEmptyDOMElement()
    expect(screen.queryByText('home page')).not.toBeInTheDocument()
  })

  it('sends someone who is already signed in to the home page', async () => {
    renderLogin([200, session])

    await waitFor(() => expect(screen.getByText('home page')).toBeInTheDocument())
  })
})
