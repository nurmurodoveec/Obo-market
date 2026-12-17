import { Link, Outlet } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { Preferences } from '@/shared/ui/Preferences'
import styles from './StaffEntryLayout.module.css'

/** The plain frame around the two pages staff see before the workspace: sign-in and password. */
export function StaffEntryLayout() {
  const { t } = useI18n()
  return (
    <div className={styles.shell} data-skin="workspace">
      <header className={styles.top}>
        <Link to="/" className={styles.brand} aria-label="obo — obo.markets">
          <img src="/logo.png" alt="obo" height={34} />
        </Link>
        <span className={styles.title}>{t('admin.title')}</span>
        <Preferences id="staff-entry-language" />
      </header>
      <main id="main-content">
        <Outlet />
      </main>
    </div>
  )
}
