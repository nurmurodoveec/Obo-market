import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { EmptyState, Skeleton } from '@/shared/ui/states'
import type { Session } from '../model'
import { useSession } from '../session'
import styles from './CustomerOnly.module.css'

interface CustomerOnlyProps {
  /** What a visitor who is not signed in as a customer is told. */
  prompt: MessageKey
  children: (session: Session) => ReactNode
}

/**
 * Shows its content to a signed-in customer and a sign-in prompt to everyone else. The content
 * is given the session, so it never has to wonder whether there is one.
 */
export function CustomerOnly({ prompt, children }: CustomerOnlyProps) {
  const { t } = useI18n()
  const session = useSession()
  if (session.data === undefined) return <Skeleton className={styles.loading} />
  if (session.data === null || session.data.user.role !== 'CUSTOMER') {
    return (
      <EmptyState
        title={t(prompt)}
        action={
          <Link to="/login" className={styles.signIn}>
            {t('auth.signIn')}
          </Link>
        }
      />
    )
  }
  return children(session.data)
}
