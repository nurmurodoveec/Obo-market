import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, Navigate } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import { fetchGuestOrder } from '../api'
import { OrderNumber } from '../components/OrderNumber'
import { readPlacedOrder } from '../storage'
import styles from './OrderPlacedPage.module.css'

/** Confirms the order this tab has just placed and shows the number to give to the shop. */
export function OrderPlacedPage() {
  const { t } = useI18n()
  const [order] = useState(readPlacedOrder)
  // A guest can ask how their order is doing; a customer will find it in their account.
  const current = useQuery({
    queryKey: ['order', 'guest', order?.publicToken],
    enabled: Boolean(order?.publicToken),
    queryFn: ({ signal }) => fetchGuestOrder(order?.publicToken ?? '', signal),
  })

  if (!order) return <Navigate to="/catalog" replace />

  return (
    <section className={`page ${styles.page}`}>
      <div className={styles.card}>
        <h1>{t('order.done.title')}</h1>
        <div className={styles.number}>
          <p>{t('order.number')}</p>
          <OrderNumber number={order.number} />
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
        {/* A customer's order is in their account; a guest has only this page. */}
        {order.publicToken === null && (
          <Link to={`/account/orders/${order.id}`} className={styles.toOrders}>
            {t('orders.title')}
          </Link>
        )}
      </div>
    </section>
  )
}
