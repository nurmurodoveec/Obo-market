import { keepPreviousData, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query'
import { sessionKey, useSession } from '@/features/auth/session'
import { ApiError } from '@/shared/api/http'
import { fetchCategories, fetchProduct, fetchProducts, type ProductQuery } from './api'

export const catalogKeys = {
  categories: ['catalog', 'categories'] as const,
  products: (query: ProductQuery, viewer: string) =>
    ['catalog', 'products', viewer, query] as const,
  product: (id: string, viewer: string) => ['catalog', 'product', viewer, id] as const,
}

export function useCategories() {
  return useQuery({
    queryKey: catalogKeys.categories,
    queryFn: ({ signal }) => fetchCategories(signal),
  })
}

/**
 * Whose prices the catalog is shown at: `'guest'`, or the signed-in user with whether they buy at
 * wholesale prices, so that signing in or out, or being approved, reads the prices again.
 * Undefined until it is known whether anyone is signed in; nothing is shown at a guest's prices
 * in the meantime only to change a moment later.
 *
 * A user who must first change a temporary password is shown the public catalog: the API answers
 * them nothing else until they have.
 */
export function useCatalogViewer(): string | undefined {
  const session = useSession()
  if (session.data === undefined) return session.isError ? 'guest' : undefined
  const user = session.data?.user
  if (!user || user.mustChangePassword) return 'guest'
  return `${user.id}:${user.wholesaleApproved ? 'wholesale' : 'retail'}`
}

/**
 * Reads with the viewer's own prices. A session that ended since this browser last asked is
 * refused by the API; the browser then asks who is signed in again and shows the public catalog,
 * which is what a guest sees.
 */
async function withOwnPrices<T>(
  queryClient: QueryClient,
  viewer: string,
  read: (ownPrices: boolean) => Promise<T>,
): Promise<T> {
  if (viewer === 'guest') return read(false)
  try {
    return await read(true)
  } catch (error) {
    if (!(error instanceof ApiError) || error.status !== 401) throw error
    void queryClient.invalidateQueries({ queryKey: sessionKey })
    return read(false)
  }
}

export function useProducts(query: ProductQuery) {
  const queryClient = useQueryClient()
  const viewer = useCatalogViewer()
  return useQuery({
    queryKey: catalogKeys.products(query, viewer ?? 'guest'),
    enabled: viewer !== undefined,
    queryFn: ({ signal }) =>
      withOwnPrices(queryClient, viewer ?? 'guest', (ownPrices) =>
        fetchProducts(query, signal, ownPrices),
      ),
    placeholderData: keepPreviousData,
  })
}

export function useProduct(id: string) {
  const queryClient = useQueryClient()
  const viewer = useCatalogViewer()
  return useQuery({
    queryKey: catalogKeys.product(id, viewer ?? 'guest'),
    enabled: viewer !== undefined,
    queryFn: ({ signal }) =>
      withOwnPrices(queryClient, viewer ?? 'guest', (ownPrices) =>
        fetchProduct(id, signal, ownPrices),
      ),
  })
}
