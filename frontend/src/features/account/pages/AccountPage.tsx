import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { fetchProfile } from '@/features/auth/api'
import { CustomerOnly } from '@/features/auth/components/CustomerOnly'
import type { Session } from '@/features/auth/model'
import { sessionKey, useSignOut } from '@/features/auth/session'
import { fetchOrders } from '@/features/orders/api'
import { OrderRow } from '@/features/orders/components/OrderRow'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { ErrorState, Skeleton } from '@/shared/ui/states'
import styles from './AccountPage.module.css'

const RECENT_ORDERS = 3

/** The signed-in customer's account: who they are to the shop, their latest orders, security. */
export function AccountPage() {
  const { t } = useI18n()
  return (
    <section className={`page ${styles.page}`}>
      <h1>{t('account.title')}</h1>
      <CustomerOnly prompt="account.signIn">
        {(session) => <Account session={session} />}
      </CustomerOnly>
    </section>
  )
}

function Account({ session }: { session: Session }) {
  const { t } = useI18n()
  const location = useLocation()
  const queryClient = useQueryClient()
  const signOut = useSignOut()
  // The session may be hours old; whether wholesale prices are approved is read afresh.
  const profile = useQuery({
    queryKey: ['account', 'profile', session.user.id],
    queryFn: ({ signal }) => fetchProfile(signal),
  })
  const user = profile.data ?? session.user
  useEffect(() => {
    if (profile.data) {
      queryClient.setQueryData<Session | null>(sessionKey, (current) =>
        current && current.user.id === profile.data.id
          ? { ...current, user: profile.data }
          : current,
      )
    }
  }, [profile.data, queryClient])
  const orders = useQuery({
    queryKey: ['orders', session.user.id, 'recent'],
    queryFn: ({ signal }) => fetchOrders(1, signal, RECENT_ORDERS),
  })
  const passwordChanged = (location.state as { passwordChanged?: boolean } | null)?.passwordChanged

  return (
    <div className={styles.layout}>
      {passwordChanged && (
        <p className={styles.notice} role="status">
          {t('account.passwordChanged')}
        </p>
      )}
      <div className={styles.card}>
        <h2>{t('account.profile')}</h2>
        <dl className={styles.facts}>
          <div>
            <dt>{t('account.name')}</dt>
            <dd>{user.displayName}</dd>
          </div>
          <div>
            <dt>{t('account.phone')}</dt>
            <dd>{user.phone}</dd>
          </div>
          <div>
            <dt>{t('account.prices')}</dt>
            <dd>
              {t(user.wholesaleApproved ? 'account.prices.wholesale' : 'account.prices.retail')}
            </dd>
          </div>
        </dl>
        {!user.wholesaleApproved && <p className={styles.note}>{t('account.prices.note')}</p>}
      </div>

      <div className={styles.card}>
        <h2>{t('account.security')}</h2>
        <div className={styles.actions}>
          <Link to="/account/password" className={styles.secondary}>
            {t('account.changePassword')}
          </Link>
          <button
            type="button"
            className={styles.secondary}
            disabled={signOut.isPending}
            onClick={() => signOut.mutate(session)}
          >
            {t('auth.signOut')}
          </button>
        </div>
      </div>

      <div className={`${styles.card} ${styles.orders}`}>
        <div className={styles.cardHead}>
          <h2>{t('account.recentOrders')}</h2>
          <Link to="/account/orders" className={styles.link}>
            {t('orders.all')}
          </Link>
        </div>
        {orders.isError && <ErrorState onRetry={() => void orders.refetch()} />}
        {!orders.data && !orders.isError && <Skeleton className={styles.loading} />}
        {orders.data &&
          (orders.data.items.length === 0 ? (
            <p className={styles.note}>{t('orders.empty')}</p>
          ) : (
            <ul className={styles.orderList}>
              {orders.data.items.map((order) => (
                <OrderRow key={order.id} order={order} />
              ))}
            </ul>
          ))}
      </div>
    </div>
  )
}
