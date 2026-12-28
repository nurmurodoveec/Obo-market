import { getJson } from '@/shared/api/http'
import { categoryListSchema, productPageSchema, productResponseSchema } from './model'

export interface ProductQuery {
  page?: number
  limit?: number
  query?: string
  category?: string
}

/**
 * Where products are read from. The public catalog always answers with retail prices. The
 * catalog under `/api/catalog` answers with the prices of whoever is signed in: wholesale and
 * personal prices for a customer approved for them, retail for everyone else. It refuses a
 * session cookie that is no longer live, so it is asked only on behalf of a signed-in user.
 */
function productsPath(ownPrices: boolean) {
  return ownPrices ? '/api/catalog/products' : '/api/products'
}

export function fetchCategories(signal?: AbortSignal) {
  return getJson('/api/categories', categoryListSchema, signal).then((body) => body.items)
}

export function fetchProducts(
  { page = 1, limit = 24, query, category }: ProductQuery,
  signal?: AbortSignal,
  ownPrices = false,
) {
  const params = new URLSearchParams({ page: String(page), limit: String(limit) })
  if (query) params.set('query', query)
  if (category) params.set('category', category)
  return getJson(`${productsPath(ownPrices)}?${params}`, productPageSchema, signal)
}

export function fetchProduct(id: string, signal?: AbortSignal, ownPrices = false) {
  return getJson(
    `${productsPath(ownPrices)}/${encodeURIComponent(id)}`,
    productResponseSchema,
    signal,
  ).then((body) => body.item)
}
