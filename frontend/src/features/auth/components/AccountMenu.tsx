import { Link } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { SignOutIcon, UserIcon } from '@/shared/ui/icons'
import { useSession, useSignOut } from '../session'
import styles from './AccountMenu.module.css'

/** The account corner of the header: a sign-in link for a guest; for someone signed in, their
 * name as the way to their account (staff: to their workspace), and sign-out. */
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
      {current.user.role === 'CUSTOMER' ? (
        <Link
          to="/account"
          className={styles.orders}
          aria-label={t('account.title')}
          title={t('account.title')}
        >
          <UserIcon />
          <span className={styles.name}>{current.user.displayName}</span>
        </Link>
      ) : (
        <Link
          to="/admin"
          className={styles.orders}
          aria-label={t('admin.title')}
          title={t('admin.title')}
        >
          <UserIcon />
          <span className={styles.name}>{current.user.displayName}</span>
        </Link>
      )}
      <button
        type="button"
        className={styles.signOut}
        disabled={signOut.isPending}
        aria-label={t('auth.signOut')}
        title={t('auth.signOut')}
        onClick={() => signOut.mutate(current)}
      >
        {/* On a phone there is room for the icon only; the label stays for screen readers. */}
        <SignOutIcon />
        <span>{t('auth.signOut')}</span>
      </button>
    </div>
  )
}
