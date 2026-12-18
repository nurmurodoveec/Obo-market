import type { SaleUnit } from '@/features/catalog/model'
import type { Session } from '@/features/auth/model'
import { getJson, sendJson } from '@/shared/api/http'
import { doneSchema } from '../model'
import { personalPriceListSchema, personalPriceResultSchema, type PersonalPrice } from './model'

const csrf = (session: Session) => ({ csrfToken: session.csrfToken })
const prices = (customerId: string) =>
  `/api/admin/customers/${encodeURIComponent(customerId)}/price-overrides`

/** One customer's personal prices, by product and then by package. */
export async function fetchPersonalPrices(
  customerId: string,
  signal?: AbortSignal,
): Promise<PersonalPrice[]> {
  return (await getJson(prices(customerId), personalPriceListSchema, signal)).items
}

export interface PriceAgreement {
  productId: string
  unit: SaleUnit
  /** Whole so'm. */
  amount: bigint
  /** The version of the price being changed; `null` for a first agreement. */
  version: number | null
}

/** Agrees a price, or changes the one agreed before. */
export async function agreePersonalPrice(
  customerId: string,
  { productId, unit, amount, version }: PriceAgreement,
  session: Session,
): Promise<PersonalPrice> {
  const body = { priceUzs: amount.toString(), version }
  const path = `${prices(customerId)}/${encodeURIComponent(productId)}/${unit}`
  return (await sendJson('PUT', path, body, personalPriceResultSchema, csrf(session))).item
}

/** Withdraws a personal price: the customer pays by the price lists again. */
export function withdrawPersonalPrice(price: PersonalPrice, session: Session) {
  const path = `${prices(price.customerId)}/${encodeURIComponent(price.productId)}/${price.unit}`
  return sendJson('DELETE', path, { version: price.version }, doneSchema, csrf(session))
}
