import type { Lang } from '@/shared/i18n/messages'
import type { Product, SaleUnit } from './model'

/** Units a customer can buy, in display order. The API already returns only sellable units. */
export function sellableUnits(product: Product): SaleUnit[] {
  return product.pricing.prices.map((price) => price.unit)
}

/** Price of one sale unit as a decimal string of whole so'm; throws for a unit that is not sold. */
export function priceOf(product: Product, unit: SaleUnit): string {
  const price = product.pricing.prices.find((candidate) => candidate.unit === unit)
  if (!price) throw new RangeError(`${product.sku} is not sold by ${unit}`)
  return price.priceUzs
}

/** Keep the requested unit when the product is sold that way, otherwise fall back to its first unit. */
export function resolveUnit(product: Product, requested: SaleUnit): SaleUnit {
  const units = sellableUnits(product)
  return units.includes(requested) ? requested : (units[0] ?? 'BOX')
}

interface LocalizedNames {
  nameRu: string
  nameUz: string
  nameUzc?: string | null
  nameEn?: string | null
}

/** A name in the requested language, falling back to Uzbek, then Russian. Never invents a translation. */
export function localizedName(names: LocalizedNames, lang: Lang): string {
  const byLang: Record<Lang, string | null | undefined> = {
    uz: names.nameUz,
    uzc: names.nameUzc,
    ru: names.nameRu,
    en: names.nameEn,
  }
  return byLang[lang]?.trim() || names.nameUz.trim() || names.nameRu.trim()
}
