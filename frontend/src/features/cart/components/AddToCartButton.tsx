import type { SaleUnit } from '@/features/catalog/model'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { cart, MAX_QUANTITY, useCartQuantity } from '../store'
import styles from './AddToCartButton.module.css'

interface AddToCartButtonProps {
  productId: string
  unit: SaleUnit
  /** The product's name, for screen readers: there are many such buttons on a page. */
  productName: string
  size?: 'compact' | 'large'
}

/** Adds one more of the chosen unit, and says how many are already in the cart. */
export function AddToCartButton({
  productId,
  unit,
  productName,
  size = 'compact',
}: AddToCartButtonProps) {
  const { t } = useI18n()
  const inCart = useCartQuantity(productId, unit)
  const label = inCart > 0 ? t('cart.inCart', { count: inCart }) : t('cart.add')
  return (
    <button
      type="button"
      className={[styles.button, styles[size], inCart > 0 ? styles.added : '']
        .filter(Boolean)
        .join(' ')}
      aria-label={`${label}: ${productName}, ${t(`unit.${unit}`)}`}
      disabled={inCart >= MAX_QUANTITY}
      onClick={() => cart.add(productId, unit)}
    >
      {label}
    </button>
  )
}
