import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, Navigate } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import { fetchGuestOrder } from '../api'
import { readPlacedOrder } from '../storage'
import styles from './OrderPlacedPage.module.css'

/** Confirms the order this tab has just placed and shows the number to give to the shop. */
export function OrderPlacedPage() {
  const { t } = useI18n()
  const [order] = useState(readPlacedOrder)
  const [copied, setCopied] = useState(false)
  // A guest can ask how their order is doing; a customer will find it in their account.
  const current = useQuery({
    queryKey: ['order', 'guest', order?.publicToken],
    enabled: Boolean(order?.publicToken),
    queryFn: ({ signal }) => fetchGuestOrder(order?.publicToken ?? '', signal),
  })

  if (!order) return <Navigate to="/catalog" replace />

  const copy = () => {
    void navigator.clipboard
      .writeText(order.number)
      .then(() => setCopied(true))
      .catch(() => setCopied(false))
  }
  const [prefix, digits = ''] = order.number.split('-')

  return (
    <section className={`page ${styles.page}`}>
      <div className={styles.card}>
        <h1>{t('order.done.title')}</h1>
        <div className={styles.number}>
          <p>{t('order.number')}</p>
          <strong aria-label={order.number}>
            <span>{prefix}</span>
            {(digits.match(/.{1,4}/g) ?? []).map((group, index) => (
              <span key={index}>{group}</span>
            ))}
          </strong>
          <button type="button" onClick={copy} aria-live="polite">
            {copied ? t('order.copied') : t('order.copy')}
          </button>
        </div>
        <dl className={styles.facts}>
          <div>
            <dt>{t('cart.total')}</dt>
            <dd>
              {formatUzs(order.totalUzs)} {t('currency')}
            </dd>
          </div>
          <div>
            <dt>{t('checkout.method')}</dt>
            <dd>{t(`checkout.method.${order.deliveryMethod}`)}</dd>
          </div>
          <div>
            <dt>{t('order.status')}</dt>
            <dd>{t(`order.status.${current.data?.status ?? order.status}`)}</dd>
          </div>
          <div>
            <dt>{t('order.placedAt')}</dt>
            <dd>{formatDateTime(order.createdAt)}</dd>
          </div>
        </dl>
        <p className={styles.next}>{t('order.done.next')}</p>
        <p className={styles.note}>{t('order.notPayment')}</p>
        <Link to="/catalog" className={styles.again}>
          {t('order.done.new')}
        </Link>
      </div>
    </section>
  )
}
