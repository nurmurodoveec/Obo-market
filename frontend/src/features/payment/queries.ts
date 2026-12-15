import { useQuery } from '@tanstack/react-query'
import { useSession } from '@/features/auth/session'
import { fetchCurrentPayment } from './api'

/**
 * Whether the signed-in customer pays first, and their open payment step. Guests and staff have
 * no payment step: for them the query stays idle and `data` is undefined.
 */
export function useCurrentPayment() {
  const session = useSession()
  const customer = session.data?.user.role === 'CUSTOMER' ? session.data.user.id : null
  return useQuery({
    queryKey: ['payment', 'current', customer],
    enabled: customer !== null,
    queryFn: ({ signal }) => fetchCurrentPayment(signal),
    staleTime: 0,
  })
}
