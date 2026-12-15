import { afterEach, describe, expect, it, vi } from 'vitest'
import { fetchSession, registerCustomer, signOut } from './api'
import type { Session } from './model'

const session: Session = {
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

function respondWith(...answers: Array<[status: number, body: unknown]>) {
  const fetchMock = vi.fn<typeof fetch>()
  for (const [status, body] of answers) {
    fetchMock.mockResolvedValueOnce(new Response(JSON.stringify(body), { status }))
  }
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

afterEach(() => vi.unstubAllGlobals())

describe('auth api', () => {
  it('reads a guest as null instead of an error', async () => {
    respondWith([401, { error: { code: 'UNAUTHENTICATED', message: '', requestId: '' } }])

    await expect(fetchSession()).resolves.toBeNull()
  })

  it('rejects a session that does not match the contract', async () => {
    respondWith([200, { ...session, csrfToken: 'short' }])

    await expect(fetchSession()).rejects.toMatchObject({ code: 'INVALID_RESPONSE' })
  })

  it('registers in two steps, sending the context token back in the header', async () => {
    const fetchMock = respondWith([200, { csrfToken: 'r'.repeat(43) }], [201, session])

    const result = await registerCustomer({
      displayName: 'Aziz Karimov',
      phone: '90 123 45 67',
      password: 'samarqand-non-2026',
    })

    expect(result.user.displayName).toBe('Aziz Karimov')
    const [path, request] = fetchMock.mock.calls[1] ?? []
    expect(path).toBe('/api/auth/register')
    expect(request?.method).toBe('POST')
    expect(request?.headers).toMatchObject({
      'content-type': 'application/json',
      'x-csrf-token': 'r'.repeat(43),
    })
    expect(JSON.parse(String(request?.body))).toEqual({
      displayName: 'Aziz Karimov',
      phone: '90 123 45 67',
      password: 'samarqand-non-2026',
    })
  })

  it("signs out with the session's own CSRF token", async () => {
    const fetchMock = respondWith([200, { ok: true }])

    await signOut(session)

    const [path, request] = fetchMock.mock.calls[0] ?? []
    expect(path).toBe('/api/auth/logout')
    expect(request?.headers).toMatchObject({ 'x-csrf-token': session.csrfToken })
  })
})
