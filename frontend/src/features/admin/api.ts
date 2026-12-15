import { sessionSchema, type Session } from '@/features/auth/model'
import { getJson, postJson, sendJson } from '@/shared/api/http'
import {
  accountPageSchema,
  accountResultSchema,
  normalizeFilter,
  PAGE_SIZE,
  staffAccessSchema,
  temporaryAccessSchema,
  type Account,
  type AccountFilter,
  type AccountPage,
  type NewAccount,
  type StaffAccess,
  type TemporaryAccess,
} from './model'

const ACCOUNTS = '/api/admin/accounts'

export interface StaffCredentials {
  role: 'ADMIN' | 'EMPLOYEE'
  login: string
  password: string
}

export function signInStaff({ role, login, password }: StaffCredentials): Promise<Session> {
  return postJson('/api/auth/login', { role, identifier: login, password }, sessionSchema)
}

export function fetchStaffAccess(signal?: AbortSignal): Promise<StaffAccess> {
  return getJson('/api/admin/access', staffAccessSchema, signal)
}

export function fetchAccounts(filter: AccountFilter, signal?: AbortSignal): Promise<AccountPage> {
  const { role, customerType, sort, query, page } = normalizeFilter(filter)
  const params = new URLSearchParams({ page: String(page), limit: String(PAGE_SIZE) })
  if (role) params.set('role', role)
  if (customerType) params.set('customerType', customerType)
  if (role) params.set('sort', sort)
  if (query) params.set('query', query)
  return getJson(`${ACCOUNTS}?${params}`, accountPageSchema, signal)
}

export function createAccount(account: NewAccount, session: Session): Promise<TemporaryAccess> {
  return postJson(ACCOUNTS, account, temporaryAccessSchema, { csrfToken: session.csrfToken })
}

export async function setAccountEnabled(
  account: Account,
  enabled: boolean,
  session: Session,
): Promise<Account> {
  const result = await sendJson(
    'PATCH',
    `${ACCOUNTS}/${account.id}`,
    { enabled },
    accountResultSchema,
    { csrfToken: session.csrfToken },
  )
  return result.account
}

/**
 * Grants or withdraws wholesale prices. The API is told what this screen was showing, and
 * refuses with `ACCOUNT_STALE` when someone else changed it meanwhile.
 */
export async function setWholesaleApproved(
  account: Account,
  approved: boolean,
  session: Session,
): Promise<Account> {
  const result = await sendJson(
    'PATCH',
    `${ACCOUNTS}/${account.id}/wholesale`,
    { approved, expectedApproved: account.wholesaleApproved },
    accountResultSchema,
    { csrfToken: session.csrfToken },
  )
  return result.account
}

export function resetAccountPassword(account: Account, session: Session): Promise<TemporaryAccess> {
  return postJson(`${ACCOUNTS}/${account.id}/reset-password`, {}, temporaryAccessSchema, {
    csrfToken: session.csrfToken,
  })
}
