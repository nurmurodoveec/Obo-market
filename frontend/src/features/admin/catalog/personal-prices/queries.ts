import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import type { Session } from '@/features/auth/model'
import { whenBusy } from '../../queries'
import { managedCatalogKeys } from '../queries'
import {
  agreePersonalPrice,
  fetchPersonalPrices,
  withdrawPersonalPrice,
  type PriceAgreement,
} from './api'
import type { PersonalPrice } from './model'

const pricesKey = (customerId: string) =>
  [...managedCatalogKeys.all, 'personal-prices', customerId] as const

/**
 * @param enabled false for someone the API would refuse anyway, so the question is never sent
 */
export function usePersonalPrices(customerId: string, enabled: boolean) {
  return useQuery({
    queryKey: pricesKey(customerId),
    queryFn: ({ signal }) => fetchPersonalPrices(customerId, signal),
    enabled,
    retry: whenBusy,
  })
}

/**
 * Whatever the answer, the list is read again: a refusal means it is not what was shown. A
 * change the API could not fit in between others was not made, so it is sent again as it is.
 */
function useRefreshPrices(customerId: string) {
  const queryClient = useQueryClient()
  return () => queryClient.invalidateQueries({ queryKey: pricesKey(customerId) })
}

export function useAgreePersonalPrice(customerId: string, session: Session) {
  return useMutation({
    mutationFn: (agreement: PriceAgreement) => agreePersonalPrice(customerId, agreement, session),
    retry: whenBusy,
    onSettled: useRefreshPrices(customerId),
  })
}

export function useWithdrawPersonalPrice(customerId: string, session: Session) {
  return useMutation({
    mutationFn: (price: PersonalPrice) => withdrawPersonalPrice(price, session),
    retry: whenBusy,
    onSettled: useRefreshPrices(customerId),
  })
}
