import { ApiError, getJson, postJson } from '@/shared/api/http'
import { registrationContextSchema, sessionSchema, signedOutSchema, type Session } from './model'

/** The current session, or null when nobody is signed in. */
export async function fetchSession(signal?: AbortSignal): Promise<Session | null> {
  try {
    return await getJson('/api/auth/session', sessionSchema, signal)
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) return null
    throw error
  }
}

export interface Credentials {
  phone: string
  password: string
}

export function signIn({ phone, password }: Credentials): Promise<Session> {
  return postJson(
    '/api/auth/login',
    { role: 'CUSTOMER', identifier: phone, password },
    sessionSchema,
  )
}

export interface Registration extends Credentials {
  displayName: string
}

/** Registration takes two steps: the API first hands out a token that proves the request started here. */
export async function registerCustomer(registration: Registration): Promise<Session> {
  const context = await getJson('/api/auth/registration-context', registrationContextSchema)
  return postJson('/api/auth/register', registration, sessionSchema, {
    csrfToken: context.csrfToken,
  })
}

export async function signOut(session: Session): Promise<void> {
  await postJson('/api/auth/logout', {}, signedOutSchema, { csrfToken: session.csrfToken })
}
