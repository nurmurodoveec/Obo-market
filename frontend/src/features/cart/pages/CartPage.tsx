import { Link } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatUzs } from '@/shared/lib/money'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import type { QuoteItem } from '../model'
import { useCartQuote } from '../queries'
import { cart, MAX_QUANTITY, useCartLines } from '../store'
import styles from './CartPage.module.css'

/** The cart, priced by the server for whoever is looking at it. */
export function CartPage() {
  const { t } = useI18n()
  const lines = useCartLines()
  const quote = useCartQuote(lines)

  if (lines.length === 0) {
    return (
      <section className={`page ${styles.page}`}>
        <h1>{t('cart.title')}</h1>
        <EmptyState
          title={t('cart.empty')}
          action={
            <Link to="/catalog" className={styles.toCatalog}>
              {t('cart.toCatalog')}
            </Link>
          }
        />
      </section>
    )
  }

  return (
    <section className={`page ${styles.page}`}>
      <header className={styles.head}>
        <h1>{t('cart.title')}</h1>
        <button type="button" className={styles.clear} onClick={() => cart.clear()}>
          {t('cart.clear')}
        </button>
      </header>
      {quote.isError && <ErrorState onRetry={() => void quote.refetch()} />}
      {!quote.data && !quote.isError && <Skeleton className={styles.loading} />}
      {quote.data && (
        <div className={styles.layout}>
          <ul className={styles.lines} aria-label={t('cart.lines')}>
            {quote.data.items.map((item) => (
              <CartRow key={`${item.productId}:${item.unit}`} item={item} />
            ))}
          </ul>
          <aside className={styles.summary} aria-live="polite">
            <p>{t('cart.total')}</p>
            <strong>
              {formatUzs(quote.data.totalUzs)} {t('currency')}
            </strong>
            {quote.data.items.every((item) => item.status === 'AVAILABLE') ? (
              <Link to="/checkout" className={styles.checkout}>
                {t('cart.checkout')}
              </Link>
            ) : (
              <p className={styles.fixFirst}>{t('cart.fixFirst')}</p>
            )}
          </aside>
        </div>
      )}
    </section>
  )
}

function CartRow({ item }: { item: QuoteItem }) {
  const { t, lang } = useI18n()
  const name = (lang === 'ru' ? item.nameRu : item.nameUz) ?? item.nameUz ?? item.nameRu
  const available = item.status === 'AVAILABLE'
  const setQuantity = (quantity: number) => cart.setQuantity(item.productId, item.unit, quantity)

  return (
    <li className={styles.row} data-unavailable={!available || undefined}>
      <div className={styles.what}>
        {name ? (
          <Link to={`/product/${item.productId}`} className={styles.name}>
            {name}
          </Link>
        ) : (
          <p className={styles.name}>{t('cart.unavailable')}</p>
        )}
        <p className={styles.meta}>
          {[item.sku, t(`unit.${item.unit}`)].filter(Boolean).join(' · ')}
        </p>
        {item.status === 'UNSUPPORTED_UNIT' && (
          <p className={styles.problem}>{t('cart.unsupportedUnit')}</p>
        )}
        {item.status === 'UNAVAILABLE' && name && (
          <p className={styles.problem}>{t('cart.unavailable')}</p>
        )}
      </div>
      {available && (
        <div className={styles.stepper} role="group" aria-label={t('cart.quantity')}>
          <button
            type="button"
            aria-label={t('cart.decrease')}
            disabled={item.quantity <= 1}
            onClick={() => setQuantity(item.quantity - 1)}
          >
            −
          </button>
          <output>{item.quantity}</output>
          <button
            type="button"
            aria-label={t('cart.increase')}
            disabled={item.quantity >= MAX_QUANTITY}
            onClick={() => setQuantity(item.quantity + 1)}
          >
            +
          </button>
        </div>
      )}
      <div className={styles.money}>
        {item.lineTotalUzs && (
          <strong>
            {formatUzs(item.lineTotalUzs)} {t('currency')}
          </strong>
        )}
        {item.unitPriceUzs && (
          <span>
            {formatUzs(item.unitPriceUzs)} / {t(`unit.${item.unit}`)}
          </span>
        )}
        <button
          type="button"
          className={styles.remove}
          onClick={() => cart.remove(item.productId, item.unit)}
        >
          {t('cart.remove')}
        </button>
      </div>
    </li>
  )
}
