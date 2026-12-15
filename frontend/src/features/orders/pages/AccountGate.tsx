import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'
import type { Session } from '@/features/auth/model'
import { useSession } from '@/features/auth/session'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { EmptyState, Skeleton } from '@/shared/ui/states'
import styles from './OrdersPage.module.css'

/**
 * Shows its content to a signed-in customer and a sign-in prompt to everyone else. The content
 * is given the session, so it never has to wonder whether there is one.
 */
export function AccountGate({ children }: { children: (session: Session) => ReactNode }) {
  const { t } = useI18n()
  const session = useSession()
  if (session.data === undefined) return <Skeleton className={styles.loading} />
  if (session.data === null || session.data.user.role !== 'CUSTOMER') {
    return (
      <EmptyState
        title={t('orders.signIn')}
        action={
          <Link to="/login" className={styles.primary}>
            {t('auth.signIn')}
          </Link>
        }
      />
    )
  }
  return children(session.data)
}
