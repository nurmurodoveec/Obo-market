import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import type { Session } from '@/features/auth/model'
import { sessionKey } from '@/features/auth/session'
import { ApiError } from '@/shared/api/http'
import {
  createAccount,
  fetchAccounts,
  fetchStaffAccess,
  resetAccountPassword,
  setAccountEnabled,
  setWholesaleApproved,
  signInStaff,
} from './api'
import { normalizeFilter, type Account, type AccountFilter, type NewAccount } from './model'

export const adminKeys = {
  access: ['admin', 'access'] as const,
  accounts: ['admin', 'accounts'] as const,
  accountList: (filter: AccountFilter) => ['admin', 'accounts', normalizeFilter(filter)] as const,
}

/**
 * The API answers a staff request it could not fit in between others with `RBAC_STALE` or
 * `CATALOG_BUSY`: asking again works.
 */
export const whenBusy = (failures: number, error: unknown) =>
  failures < 3 && error instanceof ApiError && ['RBAC_STALE', 'CATALOG_BUSY'].includes(error.code)

export function useStaffSignIn() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: signInStaff,
    onSuccess: (session) => queryClient.setQueryData<Session | null>(sessionKey, session),
  })
}

/** What the signed-in member of staff may do. Asked only once somebody from staff is signed in. */
export function useStaffAccess(enabled: boolean) {
  return useQuery({
    queryKey: adminKeys.access,
    queryFn: ({ signal }) => fetchStaffAccess(signal),
    enabled,
    retry: whenBusy,
  })
}

/**
 * @param enabled false for someone the API would refuse anyway, so the question is never sent
 */
export function useAccounts(filter: AccountFilter, enabled: boolean) {
  return useQuery({
    queryKey: adminKeys.accountList(filter),
    queryFn: ({ signal }) => fetchAccounts(filter, signal),
    enabled,
    placeholderData: keepPreviousData,
    // Accounts are changed by other administrators and by customers registering.
    staleTime: 10_000,
  })
}

export function useCreateAccount(session: Session) {
  const queryClient = useQueryClient()
  return useMutation({
    // The answer may hold a temporary password: it is dropped from the cache of answers as soon
    // as the page that asked is gone, instead of staying in memory for minutes.
    gcTime: 0,
    mutationFn: (account: NewAccount) => createAccount(account, session),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: adminKeys.accounts }),
  })
}

export type AccountChange = 'grant' | 'withdraw' | 'disable' | 'enable' | 'reset'

/**
 * One change to one account. Whatever the outcome the lists are read again: after a success they
 * are out of date, and after a refusal the reason usually is that they already were.
 */
export function useChangeAccount(session: Session) {
  const queryClient = useQueryClient()
  return useMutation({
    // The answer may hold a temporary password: it is dropped from the cache of answers as soon
    // as the page that asked is gone, instead of staying in memory for minutes.
    gcTime: 0,
    mutationFn: async ({ account, change }: { account: Account; change: AccountChange }) => {
      switch (change) {
        case 'grant':
          return { account: await setWholesaleApproved(account, true, session) }
        case 'withdraw':
          return { account: await setWholesaleApproved(account, false, session) }
        case 'disable':
          return { account: await setAccountEnabled(account, false, session) }
        case 'enable':
          return { account: await setAccountEnabled(account, true, session) }
        case 'reset':
          return resetAccountPassword(account, session)
      }
    },
    onSettled: () => queryClient.invalidateQueries({ queryKey: adminKeys.accounts }),
  })
}
