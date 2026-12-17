import type { Session } from '@/features/auth/model'
import { getJson, postJson, sendJson } from '@/shared/api/http'
import {
  categoryBody,
  doneSchema,
  managedCategoryListSchema,
  managedCategoryResultSchema,
  managedProductPageSchema,
  managedProductResultSchema,
  normalizeProductFilter,
  PRODUCT_PAGE_SIZE,
  productBody,
  type CategoryDraft,
  type ManagedCategory,
  type ManagedProduct,
  type ManagedProductPage,
  type ProductDraft,
  type ProductFilter,
} from './model'

const PRODUCTS = '/api/admin/products'
const CATEGORIES = '/api/admin/categories'
const csrf = (session: Session) => ({ csrfToken: session.csrfToken })

export function fetchManagedProducts(
  filter: ProductFilter,
  signal?: AbortSignal,
): Promise<ManagedProductPage> {
  const { query, category, onSale, page } = normalizeProductFilter(filter)
  const params = new URLSearchParams({ page: String(page), limit: String(PRODUCT_PAGE_SIZE) })
  if (query) params.set('query', query)
  if (category) params.set('category', category)
  if (onSale !== 'all') params.set('active', onSale)
  return getJson(`${PRODUCTS}?${params}`, managedProductPageSchema, signal)
}

export async function fetchManagedProduct(id: string, signal?: AbortSignal) {
  return (
    await getJson(`${PRODUCTS}/${encodeURIComponent(id)}`, managedProductResultSchema, signal)
  ).item
}

/**
 * Saves a product: a new one, or the stored one as the screen showed it. The API is told that
 * version and refuses with `VERSION_CONFLICT` when the product was changed meanwhile.
 */
export async function saveProduct(
  draft: ProductDraft,
  stored: ManagedProduct | null,
  session: Session,
): Promise<ManagedProduct> {
  const body = productBody(draft, stored)
  const result = stored
    ? sendJson('PATCH', `${PRODUCTS}/${stored.id}`, body, managedProductResultSchema, csrf(session))
    : postJson(PRODUCTS, body, managedProductResultSchema, csrf(session))
  return (await result).item
}

export function deleteProduct(product: ManagedProduct, session: Session) {
  const body = { version: product.version }
  return sendJson('DELETE', `${PRODUCTS}/${product.id}`, body, doneSchema, csrf(session))
}

export async function fetchManagedCategories(signal?: AbortSignal): Promise<ManagedCategory[]> {
  return (await getJson(CATEGORIES, managedCategoryListSchema, signal)).items
}

export async function saveCategory(
  draft: CategoryDraft,
  stored: ManagedCategory | null,
  session: Session,
): Promise<ManagedCategory> {
  const body = categoryBody(draft, stored)
  const result = stored
    ? sendJson(
        'PATCH',
        `${CATEGORIES}/${stored.id}`,
        body,
        managedCategoryResultSchema,
        csrf(session),
      )
    : postJson(CATEGORIES, body, managedCategoryResultSchema, csrf(session))
  return (await result).item
}

export function deleteCategory(category: ManagedCategory, session: Session) {
  const body = { version: category.version }
  return sendJson('DELETE', `${CATEGORIES}/${category.id}`, body, doneSchema, csrf(session))
}
