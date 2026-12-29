import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import type { ReactNode } from 'react'
import { createMemoryRouter, RouterProvider, type RouteObject } from 'react-router-dom'
import { vi } from 'vitest'
import { I18nProvider } from '@/shared/i18n/I18nProvider'
import { ThemeProvider } from '@/shared/theme/ThemeProvider'

/** Test support for the staff workspace: sample accounts and a stand-in for the API. */
export const user = (patch: Record<string, unknown> = {}) => ({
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
  ...patch,
})

export const administrator = user({
  id: '5c0000ad-0000-4000-8000-0000000000ad',
  role: 'ADMIN',
  login: 'owner',
  phone: null,
  customerId: null,
  displayName: 'Obo Admin',
})

export const employee = user({
  id: '5c0000ee-0000-4000-8000-0000000000ee',
  role: 'EMPLOYEE',
  login: 'dilnoza.kassa',
  phone: null,
  customerId: null,
  employeeId: '5e000000-0000-4000-8000-000000000001',
  displayName: 'Dilnoza',
})

export const CSRF = 'c'.repeat(43)
export const TEMPORARY_PASSWORD = 'T'.repeat(43)

export const sessionOf = (signedIn: ReturnType<typeof user>) => ({
  user: signedIn,
  csrfToken: CSRF,
  expiresAt: '2026-12-15T20:28:23.706Z',
})

export const pageOf = (items: unknown[], total = items.length) => ({
  items,
  pagination: { page: 1, limit: 24, total, totalPages: Math.max(1, Math.ceil(total / 24)) },
})

export const failure = (status: number, code: string) =>
  [status, { error: { code, message: code, requestId: '0' } }] as const

type Answer = readonly [status: number, body: unknown]
export interface Call {
  method: string
  path: string
  body: unknown
  csrf: string | null
}

/**
 * Replaces `fetch` with a stand-in that answers by method and path. A route may give one answer
 * for every call or a list used up in order; a call nobody expected fails the test loudly. An
 * answer with status 0 is no answer at all: the request fails as it does when the network is gone.
 */
export function api(routes: Record<string, Answer | Answer[]>) {
  const calls: Call[] = []
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof fetch>((input, init) => {
      const url = new URL(input instanceof Request ? input.url : input.toString(), 'http://shop')
      const method = init?.method ?? 'GET'
      const headers = new Headers(init?.headers)
      calls.push({
        method,
        path: url.pathname + url.search,
        body: typeof init?.body === 'string' ? (JSON.parse(init.body) as unknown) : null,
        csrf: headers.get('x-csrf-token'),
      })
      const route = routes[`${method} ${url.pathname}`]
      if (!route) return Promise.reject(new Error(`unexpected ${method} ${url.pathname}`))
      const [status, body] = isSequence(route) ? next(route) : route
      if (status === 0) return Promise.reject(new TypeError('Failed to fetch'))
      return Promise.resolve(new Response(JSON.stringify(body), { status }))
    }),
  )
  return calls
}

const isSequence = (route: Answer | Answer[]): route is Answer[] => Array.isArray(route[0])

/** The next answer of a sequence; its last answer is given to every later call. */
function next(sequence: Answer[]): Answer {
  const answer = sequence.length > 1 ? sequence.shift() : sequence[0]
  if (!answer) throw new Error('a route needs at least one answer')
  return answer
}

/**
 * Renders routes the way the app does, starting at `path`. Texts are in Uzbek. `state` is what
 * the link that led here handed over: it is there from the first render, as after a real click.
 */
export function show(routes: RouteObject[], path: string, state?: unknown) {
  const [pathname = path, search = ''] = path.split('?')
  const entry = { pathname, search: search && `?${search}`, state }
  const router = createMemoryRouter(routes, { initialEntries: [entry] })
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider
      // A question that asks again by its own rule does so at once, not after a second.
      client={
        new QueryClient({
          defaultOptions: {
            queries: { retry: false, retryDelay: 0 },
            mutations: { retryDelay: 0 },
          },
        })
      }
    >
      <ThemeProvider>
        <I18nProvider initialLang="uz">{children}</I18nProvider>
      </ThemeProvider>
    </QueryClientProvider>
  )
  render(<RouterProvider router={router} />, { wrapper })
  return router
}
