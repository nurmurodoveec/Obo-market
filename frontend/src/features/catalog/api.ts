import { getJson } from '@/shared/api/http'
import { categoryListSchema, productPageSchema, productResponseSchema } from './model'

export interface ProductQuery {
  page?: number
  limit?: number
  query?: string
  category?: string
}

export function fetchCategories(signal?: AbortSignal) {
  return getJson('/api/categories', categoryListSchema, signal).then((body) => body.items)
}

export function fetchProducts(
  { page = 1, limit = 24, query, category }: ProductQuery,
  signal?: AbortSignal,
) {
  const params = new URLSearchParams({ page: String(page), limit: String(limit) })
  if (query) params.set('query', query)
  if (category) params.set('category', category)
  return getJson(`/api/products?${params}`, productPageSchema, signal)
}

export function fetchProduct(id: string, signal?: AbortSignal) {
  return getJson(`/api/products/${encodeURIComponent(id)}`, productResponseSchema, signal).then(
    (body) => body.item,
  )
}
