import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query'
import { useSession } from '@/features/auth/session'
import { fetchCheckoutContext, quoteCart } from './api'
import type { CartLine } from './store'

/**
 * The cart priced by the server for whoever is using the browser: a guest, or the signed-in
 * customer with their own prices. Signing in or out prices it again.
 */
export function useCartQuote(lines: readonly CartLine[]) {
  const queryClient = useQueryClient()
  const session = useSession()
  const buyer = session.data?.user.id ?? 'guest'
  const contextKey = ['cart', 'context', buyer] as const

  return useQuery({
    queryKey: ['cart', 'quote', buyer, lines],
    enabled: lines.length > 0 && session.data !== undefined,
    placeholderData: keepPreviousData,
    queryFn: ({ signal }) =>
      quoteCart(
        lines,
        {
          current: () =>
            queryClient.ensureQueryData({
              queryKey: contextKey,
              queryFn: () => fetchCheckoutContext(),
              staleTime: Infinity,
            }),
          renewed: () =>
            queryClient.fetchQuery({
              queryKey: contextKey,
              queryFn: () => fetchCheckoutContext(),
              staleTime: 0,
            }),
        },
        signal,
      ),
  })
}
