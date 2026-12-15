import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Link, useSearchParams } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { fetchOrders } from '../api'
import type { OrderSummary } from '../model'
import { AccountGate } from './AccountGate'
import styles from './OrdersPage.module.css'

/** The signed-in customer's orders, newest first. */
export function OrdersPage() {
  const { t } = useI18n()
  return (
    <section className={`page ${styles.page}`}>
      <h1>{t('orders.title')}</h1>
      <AccountGate>{(session) => <Orders customer={session.user.id} />}</AccountGate>
    </section>
  )
}

function Orders({ customer }: { customer: string }) {
  const { t } = useI18n()
  const [params, setParams] = useSearchParams()
  const page = /^[1-9][0-9]{0,5}$/.test(params.get('page') ?? '') ? Number(params.get('page')) : 1
  const orders = useQuery({
    queryKey: ['orders', customer, 'list', page],
    placeholderData: keepPreviousData,
    queryFn: ({ signal }) => fetchOrders(page, signal),
  })
  const go = (next: number) => setParams(next > 1 ? { page: String(next) } : {})

  if (orders.isError) return <ErrorState onRetry={() => void orders.refetch()} />
  if (!orders.data) return <Skeleton className={styles.loading} />
  const { items, pagination } = orders.data
  if (pagination.total === 0) {
    return (
      <EmptyState
        title={t('orders.empty')}
        action={
          <Link to="/catalog" className={styles.primary}>
            {t('cart.toCatalog')}
          </Link>
        }
      />
    )
  }
  return (
    <>
      <p className={styles.note}>{t('orders.note')}</p>
      <ul className={styles.list}>
        {items.map((order) => (
          <OrderRow key={order.id} order={order} />
        ))}
      </ul>
      {pagination.totalPages > 1 && (
        <nav className={styles.pagination} aria-label={t('catalog.pagination')}>
          <button type="button" disabled={page <= 1} onClick={() => go(page - 1)}>
            {t('catalog.previous')}
          </button>
          <span>
            {page} / {pagination.totalPages}
          </span>
          <button
            type="button"
            disabled={page >= pagination.totalPages}
            onClick={() => go(page + 1)}
          >
            {t('catalog.next')}
          </button>
        </nav>
      )}
    </>
  )
}

function OrderRow({ order }: { order: OrderSummary }) {
  const { t } = useI18n()
  return (
    <li>
      <Link to={`/account/orders/${order.id}`} className={styles.row}>
        <span className={styles.when}>{formatDateTime(order.createdAt)}</span>
        <span className={styles.status} data-status={order.status}>
          {t(`order.status.${order.status}`)}
        </span>
        {/* The last eight digits are enough to tell two of one's own orders apart. */}
        <span className={styles.number} aria-label={order.number}>
          {order.number.slice(0, 4)}…{order.number.slice(-8)}
        </span>
        <span className={styles.method}>{t(`checkout.method.${order.deliveryMethod}`)}</span>
        <strong className={styles.total}>
          {formatUzs(order.totalUzs)} {t('currency')}
        </strong>
      </Link>
    </li>
  )
}
