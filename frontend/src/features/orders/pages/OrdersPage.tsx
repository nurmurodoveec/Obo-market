import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Link, useSearchParams } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { fetchOrders } from '../api'
import { OrderRow } from '../components/OrderRow'
import { CustomerOnly } from '@/features/auth/components/CustomerOnly'
import styles from './OrdersPage.module.css'

/** The signed-in customer's orders, newest first. */
export function OrdersPage() {
  const { t } = useI18n()
  return (
    <section className={`page ${styles.page}`}>
      <h1>{t('orders.title')}</h1>
      <CustomerOnly prompt="orders.signIn">
        {(session) => <Orders customer={session.user.id} />}
      </CustomerOnly>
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
