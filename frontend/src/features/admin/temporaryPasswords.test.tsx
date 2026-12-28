import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, renderHook, waitFor } from '@testing-library/react'
import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Session } from '@/features/auth/model'
import { useChangeAccount, useCreateAccount } from './queries'
import { useChangeEmployee, useCreateEmployee } from './staff/queries'
import { administrator, api, sessionOf, TEMPORARY_PASSWORD, user } from './testing/workspace'

const session = sessionOf(administrator) as Session
const aziz = user()
const dilnoza = {
  id: '5e000000-0000-4000-8000-000000000001',
  userId: '5c0000ee-0000-4000-8000-0000000000ee',
  displayName: 'Dilnoza',
  login: 'dilnoza.kassa',
  enabled: true,
  mustChangePassword: true,
  version: 4,
  roles: [],
}
const review = { reason: 'Parolini unutgan' }

/** Everything the client still remembers of its mutations, as one text to search. */
const remembered = (client: QueryClient) =>
  JSON.stringify(
    client
      .getMutationCache()
      .getAll()
      .map((mutation) => mutation.state.data),
  )

function client() {
  const queryClient = new QueryClient()
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
  )
  return { queryClient, wrapper }
}

afterEach(() => vi.unstubAllGlobals())

describe('a temporary password in the answer of a change', () => {
  it('is forgotten once the page that created the account is gone', async () => {
    api({
      'POST /api/admin/accounts': [201, { account: aziz, temporaryPassword: TEMPORARY_PASSWORD }],
    })
    const { queryClient, wrapper } = client()
    const { result, unmount } = renderHook(() => useCreateAccount(session), { wrapper })

    const answer = await act(() =>
      result.current.mutateAsync({ role: 'CUSTOMER', displayName: 'Aziz', phone: '901234567' }),
    )
    // The page gets it, to show it once.
    expect(answer.temporaryPassword).toBe(TEMPORARY_PASSWORD)
    unmount()

    await waitFor(() => expect(queryClient.getMutationCache().getAll()).toHaveLength(0))
    expect(remembered(queryClient)).not.toContain(TEMPORARY_PASSWORD)
  })

  it('is forgotten once the page that reset an account is gone', async () => {
    api({
      [`POST /api/admin/accounts/${aziz.id}/reset-password`]: [
        200,
        { account: aziz, temporaryPassword: TEMPORARY_PASSWORD },
      ],
    })
    const { queryClient, wrapper } = client()
    const { result, unmount } = renderHook(() => useChangeAccount(session), { wrapper })

    await act(() => result.current.mutateAsync({ account: aziz as never, change: 'reset' }))
    unmount()

    await waitFor(() => expect(queryClient.getMutationCache().getAll()).toHaveLength(0))
    expect(remembered(queryClient)).not.toContain(TEMPORARY_PASSWORD)
  })

  it('is forgotten once the page that created an employee is gone', async () => {
    api({
      'POST /api/admin/employees': [201, { item: dilnoza, temporaryPassword: TEMPORARY_PASSWORD }],
    })
    const { queryClient, wrapper } = client()
    const { result, unmount } = renderHook(() => useCreateEmployee(session), { wrapper })

    await act(() =>
      result.current.mutateAsync({
        employee: { displayName: dilnoza.displayName, login: dilnoza.login },
        review,
      }),
    )
    unmount()

    await waitFor(() => expect(queryClient.getMutationCache().getAll()).toHaveLength(0))
    expect(remembered(queryClient)).not.toContain(TEMPORARY_PASSWORD)
  })

  it('is forgotten once the page that reset an employee is gone', async () => {
    api({
      [`POST /api/admin/employees/${dilnoza.id}/reset-password`]: [
        200,
        { item: dilnoza, temporaryPassword: TEMPORARY_PASSWORD },
      ],
    })
    const { queryClient, wrapper } = client()
    const { result, unmount } = renderHook(() => useChangeEmployee(session), { wrapper })

    await act(() =>
      result.current.mutateAsync({ employee: dilnoza, change: { kind: 'reset' }, review }),
    )
    unmount()

    await waitFor(() => expect(queryClient.getMutationCache().getAll()).toHaveLength(0))
    expect(remembered(queryClient)).not.toContain(TEMPORARY_PASSWORD)
  })
})
