import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import type { Session } from '@/features/auth/model'
import { ApiError } from '@/shared/api/http'
import { whenBusy } from '../queries'
import {
  deleteCategory,
  deleteProduct,
  fetchManagedCategories,
  fetchManagedProduct,
  fetchManagedProducts,
  saveCategory,
  saveProduct,
  uploadProductImage,
} from './api'
import {
  normalizeProductFilter,
  type CategoryDraft,
  type ManagedCategory,
  type ManagedProduct,
  type ProductDraft,
  type ProductFilter,
} from './model'

export const managedCatalogKeys = {
  all: ['admin', 'catalog'] as const,
  products: (filter: ProductFilter) =>
    ['admin', 'catalog', 'products', normalizeProductFilter(filter)] as const,
  product: (id: string) => ['admin', 'catalog', 'product', id] as const,
  categories: ['admin', 'catalog', 'categories'] as const,
}

/** A stale record leads straight to a refused change: keep what the forms open on fresh. */
const FRESH_FOR = 10_000

/**
 * @param enabled false for someone the API would refuse anyway, so the question is never sent
 */
export function useManagedProducts(filter: ProductFilter, enabled: boolean) {
  return useQuery({
    queryKey: managedCatalogKeys.products(filter),
    queryFn: ({ signal }) => fetchManagedProducts(filter, signal),
    enabled,
    retry: whenBusy,
    placeholderData: keepPreviousData,
    staleTime: FRESH_FOR,
  })
}

export function useManagedProduct(id: string, enabled: boolean) {
  return useQuery({
    queryKey: managedCatalogKeys.product(id),
    queryFn: ({ signal }) => fetchManagedProduct(id, signal),
    enabled,
    retry: whenBusy,
    staleTime: FRESH_FOR,
  })
}

export function useManagedCategories(enabled: boolean) {
  return useQuery({
    queryKey: managedCatalogKeys.categories,
    queryFn: ({ signal }) => fetchManagedCategories(signal),
    enabled,
    retry: whenBusy,
    staleTime: FRESH_FOR,
  })
}

/**
 * After any change everything about the catalog is read again: the administrator's lists and the
 * shop's own, which shows the same products. A refusal re-reads too: its usual reason is a
 * record out of date.
 */
export function useRefreshCatalog() {
  const queryClient = useQueryClient()
  return () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: managedCatalogKeys.all }),
      queryClient.invalidateQueries({ queryKey: ['catalog'] }),
    ])
}

export function useSaveProduct(session: Session) {
  const refresh = useRefreshCatalog()
  return useMutation({
    mutationFn: ({ draft, stored }: { draft: ProductDraft; stored: ManagedProduct | null }) =>
      saveProduct(draft, stored, session),
    onSettled: refresh,
  })
}

/** The API works on two pictures at a time; told to come back, the upload is sent again. */
const whenPicturesAreBusy = (failures: number, error: unknown) =>
  failures < 2 && error instanceof ApiError && error.code === 'MEDIA_BUSY'

export function useUploadProductImage(session: Session) {
  const refresh = useRefreshCatalog()
  return useMutation({
    mutationFn: ({
      product,
      extension,
      contentBase64,
    }: {
      product: ManagedProduct
      extension: string
      contentBase64: string
    }) => uploadProductImage(product, extension, contentBase64, session),
    retry: whenPicturesAreBusy,
    onSettled: refresh,
  })
}

export function useDeleteProduct(session: Session) {
  const refresh = useRefreshCatalog()
  return useMutation({
    mutationFn: (product: ManagedProduct) => deleteProduct(product, session),
    onSettled: refresh,
  })
}

export function useSaveCategory(session: Session) {
  const refresh = useRefreshCatalog()
  return useMutation({
    mutationFn: ({ draft, stored }: { draft: CategoryDraft; stored: ManagedCategory | null }) =>
      saveCategory(draft, stored, session),
    onSettled: refresh,
  })
}

export function useDeleteCategory(session: Session) {
  const refresh = useRefreshCatalog()
  return useMutation({
    mutationFn: (category: ManagedCategory) => deleteCategory(category, session),
    onSettled: refresh,
  })
}
