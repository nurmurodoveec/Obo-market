import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query'
import { useMemo } from 'react'
import { useSession } from '@/features/auth/session'
import { fetchCheckoutContext, quoteCart, type ContextSource } from './api'
import type { CartLine } from './store'

/**
 * The checkout context of whoever is using the browser. `buyer` is the customer's id or
 * `'guest'`, and is undefined until it is known whether anyone is signed in.
 */
export function useCheckoutContext(): { buyer: string | undefined; context: ContextSource } {
  const queryClient = useQueryClient()
  const session = useSession()
  const buyer = session.data === undefined ? undefined : (session.data?.user.id ?? 'guest')
  const context = useMemo<ContextSource>(() => {
    const queryKey = ['cart', 'context', buyer ?? 'guest'] as const
    return {
      current: () =>
        queryClient.ensureQueryData({
          queryKey,
          queryFn: () => fetchCheckoutContext(),
          staleTime: Infinity,
        }),
      renewed: () =>
        queryClient.fetchQuery({ queryKey, queryFn: () => fetchCheckoutContext(), staleTime: 0 }),
    }
  }, [queryClient, buyer])
  return { buyer, context }
}

/**
 * The cart priced by the server for whoever is using the browser: a guest, or the signed-in
 * customer with their own prices. Signing in or out prices it again.
 */
export function useCartQuote(lines: readonly CartLine[]) {
  const { buyer, context } = useCheckoutContext()
  return useQuery({
    queryKey: ['cart', 'quote', buyer ?? 'guest', lines],
    enabled: lines.length > 0 && buyer !== undefined,
    placeholderData: keepPreviousData,
    queryFn: ({ signal }) => quoteCart(lines, context, signal),
  })
}
