import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  changePassword,
  fetchSession,
  registerCustomer,
  signIn,
  signOut,
  type PasswordChange,
} from './api'
import type { Session } from './model'

export const sessionKey = ['auth', 'session'] as const

/** Who is signed in. `data` is null for a guest and undefined while the answer is on its way. */
export function useSession() {
  return useQuery({
    queryKey: sessionKey,
    queryFn: ({ signal }) => fetchSession(signal),
    // The API ends an idle session after 30 minutes; ask again before trusting an old answer.
    staleTime: 5 * 60_000,
  })
}

export function useSignIn() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: signIn,
    onSuccess: (session) => queryClient.setQueryData<Session | null>(sessionKey, session),
  })
}

export function useRegister() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: registerCustomer,
    onSuccess: (session) => queryClient.setQueryData<Session | null>(sessionKey, session),
  })
}

export function useSignOut() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: signOut,
    // Whatever the API answered, this browser no longer shows anyone as signed in.
    onSettled: () => queryClient.setQueryData<Session | null>(sessionKey, null),
  })
}

/** Changes the password; the session that comes back replaces the one this browser held. */
export function useChangePassword() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ change, session }: { change: PasswordChange; session: Session }) =>
      changePassword(change, session),
    onSuccess: (session) => queryClient.setQueryData<Session | null>(sessionKey, session),
  })
}
