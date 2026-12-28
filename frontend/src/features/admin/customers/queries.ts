import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import type { Session } from '@/features/auth/model'
import { adminKeys } from '../queries'
import { changeCustomerProfile, fetchCustomerProfile } from './api'
import type { CustomerProfile, ProfileChange } from './model'

const profileKey = (customerId: string) => ['admin', 'customers', customerId, 'profile'] as const

/**
 * @param enabled false for someone the API would refuse anyway, so the question is never sent
 */
export function useCustomerProfile(customerId: string, enabled: boolean) {
  return useQuery({
    queryKey: profileKey(customerId),
    queryFn: ({ signal }) => fetchCustomerProfile(customerId, signal),
    enabled,
  })
}

/**
 * The answer to a change is the profile as it is now. The list of accounts shows the name and the
 * number too, so it is read again; a refusal means the profile is not what was shown, so it is.
 */
export function useChangeCustomerProfile(session: Session) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ stored, change }: { stored: CustomerProfile; change: ProfileChange }) =>
      changeCustomerProfile(stored, change, session),
    onSuccess: (saved) => {
      queryClient.setQueryData(profileKey(saved.customerId), saved)
      return queryClient.invalidateQueries({ queryKey: adminKeys.accounts })
    },
    onError: (_, { stored }) =>
      queryClient.invalidateQueries({ queryKey: profileKey(stored.customerId) }),
  })
}
