import { useState, type FormEvent } from 'react'
import type { SaleUnit } from '@/features/catalog/model'
import { localizedName } from '@/features/catalog/pack'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { ErrorState } from '@/shared/ui/states'
import { Segmented } from '../../components/Segmented'
import shared from '../../Workspace.module.css'
import { UNITS_OF, type ManagedProduct } from '../model'
import { useManagedProducts } from '../queries'
import type { PriceAgreement } from './api'
import type { PersonalPrice } from './model'
import styles from './PersonalPrices.module.css'
import { PriceEntry } from './PriceEntry'

interface NewPriceFormProps {
  /** The customer's prices as they are, so that a package that has one is changed, not doubled. */
  prices: PersonalPrice[]
  pending: boolean
  error: MessageKey | null
  /** @param name what the product goes by, for the message that follows */
  onSubmit: (agreement: PriceAgreement, name: string) => void
  onCancel: () => void
}

/**
 * A price for a product the customer has none for yet: find the product, choose the package,
 * type the price. Only the packages the product has a price of its own for are offered.
 */
export function NewPriceForm({ prices, pending, error, onSubmit, onCancel }: NewPriceFormProps) {
  const { t, lang } = useI18n()
  const [query, setQuery] = useState('')
  const [product, setProduct] = useState<ManagedProduct | null>(null)
  const [unit, setUnit] = useState<SaleUnit>('BOX')
  const found = useManagedProducts(
    { query, category: null, onSale: 'all', page: 1 },
    query !== '' && product === null,
  )

  const search = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const typed = new FormData(event.currentTarget).get('q')
    setQuery(typeof typed === 'string' ? typed.trim() : '')
  }
  const agreed = product
    ? (prices.find((price) => price.productId === product.id && price.unit === unit) ?? null)
    : null

  return (
    <section className={`${shared.card} ${shared.form}`} aria-labelledby="new-price-title">
      <h2 id="new-price-title">{t('admin.prices.add.title')}</h2>
      {product === null ? (
        <>
          <form className={shared.search} role="search" onSubmit={search}>
            <label className="visually-hidden" htmlFor="new-price-search">
              {t('admin.prices.search')}
            </label>
            <input
              id="new-price-search"
              name="q"
              type="search"
              maxLength={200}
              defaultValue={query}
              placeholder={t('admin.prices.search')}
              autoFocus
            />
            <button type="submit">{t('search.submit')}</button>
          </form>
          {found.isError && <ErrorState onRetry={() => void found.refetch()} />}
          {found.data?.items.length === 0 && (
            <p className={shared.hint}>{t('admin.prices.search.none')}</p>
          )}
          {found.data && found.data.items.length > 0 && (
            <div className={shared.rows}>
              {found.data.items.map((item) => (
                <button
                  key={item.id}
                  type="button"
                  className={shared.rowAction}
                  onClick={() => {
                    setProduct(item)
                    setUnit('BOX')
                  }}
                >
                  <span className={styles.what}>
                    {/* The space keeps the name and the SKU apart when the row is read out. */}
                    <span>{localizedName(item, lang)}</span>{' '}
                    <span className={styles.sku}>{item.sku}</span>
                  </span>
                </button>
              ))}
            </div>
          )}
          {found.data && found.data.pagination.total > found.data.items.length && (
            <p className={shared.hint}>
              {t('admin.prices.search.more', {
                count: found.data.pagination.total - found.data.items.length,
              })}
            </p>
          )}
          <div className={shared.actions}>
            <button type="button" className={shared.secondary} onClick={onCancel}>
              {t('admin.cancel')}
            </button>
          </div>
        </>
      ) : (
        <>
          <div className={styles.chosen}>
            <span className={styles.what}>
              <b>{localizedName(product, lang)}</b>
              <span className={styles.sku}>{product.sku}</span>
            </span>
            <button
              type="button"
              className={shared.secondary}
              disabled={pending}
              onClick={() => setProduct(null)}
            >
              {t('admin.prices.product.other')}
            </button>
          </div>
          <Segmented
            legend={t('admin.prices.unit')}
            name="new-price-unit"
            value={unit}
            onChange={setUnit}
            options={UNITS_OF[product.packType].map((value) => ({
              value,
              label: t(`unit.${value}`),
            }))}
          />
          {/* Keyed by what is priced: another package starts from its own price, or from none. */}
          <PriceEntry
            key={`${product.id} ${unit}`}
            id="new-price"
            labelledBy="new-price-title"
            product={product}
            unit={unit}
            agreed={agreed}
            saysWhatItReplaces
            pending={pending}
            error={error}
            onSubmit={(amount) =>
              onSubmit(
                { productId: product.id, unit, amount, version: agreed?.version ?? null },
                localizedName(product, lang),
              )
            }
            onCancel={onCancel}
          />
        </>
      )}
    </section>
  )
}
