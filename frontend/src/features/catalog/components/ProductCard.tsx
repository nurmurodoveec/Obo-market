import { useState } from 'react'
import { Link } from 'react-router-dom'
import { AddToCartButton } from '@/features/cart/components/AddToCartButton'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatUzs } from '@/shared/lib/money'
import type { Product, SaleUnit } from '../model'
import { localizedName, priceOf, resolveUnit, sellableUnits } from '../pack'
import { ProductImage } from './ProductImage'
import styles from './ProductCard.module.css'

export function ProductCard({ product }: { product: Product }) {
  const { t, lang } = useI18n()
  const [requestedUnit, setRequestedUnit] = useState<SaleUnit>('BOX')
  const unit = resolveUnit(product, requestedUnit)
  const name = localizedName(product, lang)
  const pack =
    product.packType === 'A'
      ? t('pack.A', { blocks: product.blocksPerBox ?? 0, pieces: product.piecesPerBlock ?? 0 })
      : t('pack.B', { pieces: product.piecesPerBox })

  return (
    <article className={styles.card}>
      <Link to={`/product/${product.id}`} className={styles.image} aria-label={name}>
        <ProductImage src={product.imageUrl} alt={name} />
      </Link>
      <p className={styles.sku}>{product.sku}</p>
      <Link to={`/product/${product.id}`} className={styles.title} title={name}>
        {name}
      </Link>
      <p className={styles.pack}>{pack}</p>
      <div className={styles.units} role="group" aria-label={`${t('product.saleUnit')}: ${name}`}>
        {sellableUnits(product).map((candidate) => (
          <button
            key={candidate}
            type="button"
            aria-pressed={candidate === unit}
            onClick={() => setRequestedUnit(candidate)}
          >
            {t(`unit.${candidate}`)}
          </button>
        ))}
      </div>
      <p className={styles.price}>
        {formatUzs(priceOf(product, unit))} {t('currency')}
        <span> / {t(`unit.${unit}`)}</span>
      </p>
      <AddToCartButton productId={product.id} unit={unit} productName={name} />
    </article>
  )
}
