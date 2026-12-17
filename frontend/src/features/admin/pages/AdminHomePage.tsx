import { Link } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { ErrorState, Skeleton } from '@/shared/ui/states'
import { useStaffAccess } from '../queries'
import { useWorkspace } from '../workspace'
import styles from './AdminHomePage.module.css'

/** The first page of the workspace: who you are here and what you may do. */
export function AdminHomePage() {
  const { t } = useI18n()
  const { session } = useWorkspace()
  const access = useStaffAccess(true)
  const administrator = session.user.role === 'ADMIN'

  return (
    <div className={styles.page}>
      <h1>{t('admin.home.hello', { name: session.user.displayName })}</h1>

      {administrator && (
        <Link to="/admin/products" className={styles.card}>
          <h2>{t('admin.products.title')}</h2>
          <p>{t('admin.home.catalog')}</p>
        </Link>
      )}
      {administrator && (
        <Link to="/admin/accounts" className={styles.card}>
          <h2>{t('admin.accounts.title')}</h2>
          <p>{t('admin.home.accounts')}</p>
        </Link>
      )}

      <section className={styles.card} aria-labelledby="admin-access">
        <h2 id="admin-access">{t('admin.home.permissions')}</h2>
        {access.isPending && <Skeleton className={styles.loading} />}
        {access.isError && <ErrorState onRetry={() => void access.refetch()} />}
        {access.data?.headAdministrator && <p>{t('admin.home.administrator')}</p>}
        {access.data && !access.data.headAdministrator && access.data.permissions.length === 0 && (
          <p>{t('admin.home.noPermissions')}</p>
        )}
        {access.data && !access.data.headAdministrator && access.data.permissions.length > 0 && (
          <ul className={styles.permissions}>
            {access.data.permissions.map((permission) => (
              <li key={permission}>{t(`admin.permission.${permission}`)}</li>
            ))}
          </ul>
        )}
      </section>

      <p className={styles.note}>{t('admin.home.later')}</p>
    </div>
  )
}
