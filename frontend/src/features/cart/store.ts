import { useSyncExternalStore } from 'react'
import { z } from 'zod'
import { saleUnitSchema, type SaleUnit } from '@/features/catalog/model'

/** The cart lives in the browser until it is ordered; the server only ever prices it. */
const STORAGE_KEY = 'obo:cart:v1'
export const MAX_LINES = 100
export const MAX_QUANTITY = 9999

export interface CartLine {
  productId: string
  unit: SaleUnit
  quantity: number
}

const cartSchema = z
  .array(
    z.object({
      productId: z.uuid(),
      unit: saleUnitSchema,
      quantity: z.number().int().min(1).max(MAX_QUANTITY),
    }),
  )
  .max(MAX_LINES)

const EMPTY: readonly CartLine[] = Object.freeze([])
const listeners = new Set<() => void>()
let cachedRaw: string | null | undefined
let cachedLines: readonly CartLine[] = EMPTY

/** What is stored, or an empty cart when nothing usable is: storage is outside our control. */
function read(): readonly CartLine[] {
  let raw: string | null = null
  try {
    raw = window.localStorage.getItem(STORAGE_KEY)
  } catch {
    // Storage can be blocked; the cart then simply does not outlive the page.
  }
  if (raw === cachedRaw) return cachedLines
  cachedRaw = raw
  try {
    const parsed = raw === null ? null : cartSchema.safeParse(JSON.parse(raw))
    cachedLines = parsed?.success ? parsed.data : EMPTY
  } catch {
    cachedLines = EMPTY
  }
  return cachedLines
}

function write(lines: readonly CartLine[]): void {
  const raw = JSON.stringify(lines)
  cachedRaw = raw
  cachedLines = lines
  try {
    window.localStorage.setItem(STORAGE_KEY, raw)
  } catch {
    // Kept in memory for this page.
  }
  listeners.forEach((listener) => listener())
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener)
  // Another tab changed the cart.
  const onStorage = (event: StorageEvent) => {
    if (event.key === STORAGE_KEY || event.key === null) listener()
  }
  window.addEventListener('storage', onStorage)
  return () => {
    listeners.delete(listener)
    window.removeEventListener('storage', onStorage)
  }
}

const sameLine = (line: CartLine, productId: string, unit: SaleUnit) =>
  line.productId === productId && line.unit === unit

const clamp = (quantity: number) => Math.min(MAX_QUANTITY, Math.max(1, Math.trunc(quantity)))

export const cart = {
  /** Adds to the line for this product and unit, or starts one. A full cart takes no new lines. */
  add(productId: string, unit: SaleUnit, quantity = 1): void {
    const lines = read()
    const existing = lines.find((line) => sameLine(line, productId, unit))
    if (existing) {
      cart.setQuantity(productId, unit, existing.quantity + quantity)
    } else if (lines.length < MAX_LINES) {
      write([...lines, { productId, unit, quantity: clamp(quantity) }])
    }
  },
  setQuantity(productId: string, unit: SaleUnit, quantity: number): void {
    write(
      read().map((line) =>
        sameLine(line, productId, unit) ? { ...line, quantity: clamp(quantity) } : line,
      ),
    )
  },
  remove(productId: string, unit: SaleUnit): void {
    write(read().filter((line) => !sameLine(line, productId, unit)))
  },
  clear(): void {
    write(EMPTY)
  },
}

/** The cart lines, re-rendering whenever the cart changes in this tab or another. */
export function useCartLines(): readonly CartLine[] {
  return useSyncExternalStore(subscribe, read, () => EMPTY)
}

/** How many of one product and unit are in the cart; 0 when none. */
export function useCartQuantity(productId: string, unit: SaleUnit): number {
  return useCartLines().find((line) => sameLine(line, productId, unit))?.quantity ?? 0
}
