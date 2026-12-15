import { Link } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { useSession, useSignOut } from '../session'
import styles from './AccountMenu.module.css'

/** The account corner of the header: a sign-in link for a guest, name and sign-out for a customer. */
export function AccountMenu() {
  const { t } = useI18n()
  const session = useSession()
  const signOut = useSignOut()

  // Nothing until the first answer arrives, so the header never flashes the wrong state.
  if (session.data === undefined) return null
  if (session.data === null) {
    return (
      <Link to="/login" className={styles.signIn}>
        {t('auth.signIn')}
      </Link>
    )
  }
  const current = session.data
  return (
    <div className={styles.account}>
      <span className={styles.name} title={current.user.displayName}>
        {current.user.displayName}
      </span>
      <button
        type="button"
        className={styles.signOut}
        disabled={signOut.isPending}
        onClick={() => signOut.mutate(current)}
      >
        {t('auth.signOut')}
      </button>
    </div>
  )
}
