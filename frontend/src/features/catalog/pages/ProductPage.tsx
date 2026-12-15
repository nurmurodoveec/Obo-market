import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { AddToCartButton } from '@/features/cart/components/AddToCartButton'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { ApiError } from '@/shared/api/http'
import { formatUzs } from '@/shared/lib/money'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { ProductImage } from '../components/ProductImage'
import type { SaleUnit } from '../model'
import { localizedName, priceOf, resolveUnit, sellableUnits } from '../pack'
import { useProduct } from '../queries'
import styles from './ProductPage.module.css'

export function ProductPage() {
  const { id = '' } = useParams()
  const { t, lang } = useI18n()
  const product = useProduct(id)
  const [requestedUnit, setRequestedUnit] = useState<SaleUnit>('BOX')

  if (product.isPending) {
    return (
      <div className={`page ${styles.product}`}>
        <Skeleton className={styles.loading} />
      </div>
    )
  }
  if (product.isError) {
    const missing = product.error instanceof ApiError && product.error.status === 404
    return (
      <div className={`page ${styles.product}`}>
        {missing ? (
          <EmptyState
            title={t('state.notFound')}
            action={<Link to="/catalog">{t('nav.catalog')}</Link>}
          />
        ) : (
          <ErrorState onRetry={() => void product.refetch()} />
        )}
      </div>
    )
  }

  const item = product.data
  const unit = resolveUnit(item, requestedUnit)
  const name = localizedName(item, lang)
  const money = (value: string) => `${formatUzs(value)} ${t('currency')}`
  const specifications: [string, number | null][] = [
    [t('product.piecesPerBox'), item.piecesPerBox],
    [t('product.blocksPerBox'), item.blocksPerBox],
    [t('product.piecesPerBlock'), item.piecesPerBlock],
  ]

  return (
    <div className={`page ${styles.product}`}>
      <nav className={styles.breadcrumb} aria-label={t('nav.catalog')}>
        <Link to="/catalog">{t('nav.catalog')}</Link>
        <span aria-hidden="true">/</span>
        <span>{name}</span>
      </nav>
      <div className={styles.layout}>
        <div className={styles.gallery}>
          <ProductImage src={item.imageUrl} alt={name} />
        </div>
        <div className={styles.details}>
          <p className={styles.meta}>{t('product.sku', { sku: item.sku })}</p>
          <h1>{name}</h1>
          <p className={styles.price}>
            <strong>{money(priceOf(item, unit))}</strong>
            <span>/ {t(`unit.${unit}`)}</span>
          </p>

          <section className={styles.purchase} aria-labelledby="pack-title">
            <h2 id="pack-title">{t('product.choosePack')}</h2>
            <div className={styles.packs}>
              {sellableUnits(item).map((candidate) => (
                <button
                  key={candidate}
                  type="button"
                  aria-pressed={candidate === unit}
                  onClick={() => setRequestedUnit(candidate)}
                >
                  <strong>{t(`unit.${candidate}`)}</strong>
                  <span>{money(priceOf(item, candidate))}</span>
                </button>
              ))}
            </div>
          </section>

          <AddToCartButton productId={item.id} unit={unit} productName={name} size="large" />

          <section className={styles.specifications} aria-labelledby="about-title">
            <h2 id="about-title">{t('product.about')}</h2>
            <dl>
              {specifications.map(
                ([label, value]) =>
                  value !== null && (
                    <div key={label}>
                      <dt>{label}</dt>
                      <dd>{value}</dd>
                    </div>
                  ),
              )}
            </dl>
            <p className={styles.pieceInfo}>
              {t('product.pieceInfo', { price: money(item.pricing.informationalPiecePriceUzs) })}
            </p>
          </section>
        </div>
      </div>
    </div>
  )
}
