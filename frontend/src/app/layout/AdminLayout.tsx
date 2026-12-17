import { useEffect, useRef } from 'react'
import { Link, Navigate, NavLink, Outlet, useLocation } from 'react-router-dom'
import type { Workspace } from '@/features/admin/workspace'
import { useSession, useSignOut } from '@/features/auth/session'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { SignOutIcon } from '@/shared/ui/icons'
import { Preferences } from '@/shared/ui/Preferences'
import { Skeleton } from '@/shared/ui/states'
import styles from './AdminLayout.module.css'

/**
 * The staff workspace: who is signed in, the sections they may open, and the page itself.
 * Nobody gets past it without a staff session whose password is their own.
 */
export function AdminLayout() {
  const { t } = useI18n()
  const session = useSession()
  const signOut = useSignOut()
  const { pathname } = useLocation()
  const sections = useRef<HTMLElement>(null)

  // On a phone the sections scroll sideways: keep the one that is open in sight.
  useEffect(() => {
    sections.current
      ?.querySelector('[aria-current="page"]')
      ?.scrollIntoView?.({ inline: 'center', block: 'nearest' })
  }, [pathname])

  if (session.data === undefined) return <Skeleton className={styles.loading} />
  if (session.data === null || session.data.user.role === 'CUSTOMER') {
    return <Navigate to="/admin/login" replace />
  }
  if (session.data.user.mustChangePassword) return <Navigate to="/admin/password" replace />
  const current = session.data
  const workspace: Workspace = { session: current }
  const section = ({ isActive }: { isActive: boolean }) =>
    isActive ? `${styles.section} ${styles.current}` : styles.section

  return (
    <div className={styles.shell}>
      <header className={styles.top}>
        <Link to="/admin" className={styles.brand}>
          <img src="/logo.png" alt="obo" height={30} />
          <span>{t('admin.title')}</span>
        </Link>
        <Preferences id="admin-language" />
        <p className={styles.who}>
          <b>{current.user.displayName}</b>
          <span>{t(`admin.role.${current.user.role}`)}</span>
        </p>
        <button
          type="button"
          className={styles.signOut}
          disabled={signOut.isPending}
          aria-label={t('auth.signOut')}
          title={t('auth.signOut')}
          onClick={() => signOut.mutate(current)}
        >
          <SignOutIcon />
          <span>{t('auth.signOut')}</span>
        </button>
      </header>

      <nav ref={sections} className={styles.sections} aria-label={t('admin.nav.label')}>
        <NavLink to="/admin" end className={section}>
          {t('admin.nav.home')}
        </NavLink>
        {/* The administrator's own sections; the API refuses them to anyone else. */}
        {current.user.role === 'ADMIN' &&
          (['products', 'categories', 'accounts', 'employees', 'roles'] as const).map((name) => (
            <NavLink key={name} to={`/admin/${name}`} className={section}>
              {t(`admin.nav.${name}`)}
            </NavLink>
          ))}
        <Link to="/" className={`${styles.section} ${styles.away}`}>
          {t('admin.nav.shop')}
        </Link>
      </nav>

      <main id="main-content" className={styles.main}>
        <Outlet context={workspace} />
      </main>
    </div>
  )
}
