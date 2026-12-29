import { Link, Navigate, NavLink, Outlet, useLocation } from 'react-router-dom'
import { Chevron, SECTION_ICONS, type SectionIcon } from '@/features/admin/ui/icons'
import type { Workspace } from '@/features/admin/workspace'
import { useStaffAccess } from '@/features/admin/queries'
import { useSession } from '@/features/auth/session'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { Skeleton } from '@/shared/ui/states'
import styles from './AdminLayout.module.css'

/** The administrator's own sections; the API refuses them to anyone else. */
const ADMINISTRATOR_SECTIONS = [
  'finance',
  'products',
  'categories',
  'accounts',
  'employees',
  'roles',
] as const

/**
 * The staff workspace: the list of its sections and the page that is open. Nobody gets past it
 * without a staff session whose password is their own.
 *
 * It works the way a phone's settings do. On a wide screen the sections stay beside the page. On a
 * phone the first page is the list itself, a section opens over it, and its back link returns.
 */
export function AdminLayout() {
  const { t } = useI18n()
  const session = useSession()
  const { pathname } = useLocation()
  // An employee is shown the orders once it is known that their roles let them see any.
  const role = session.data?.user.mustChangePassword ? undefined : session.data?.user.role
  const access = useStaffAccess(role === 'EMPLOYEE')

  if (session.data === undefined) return <Skeleton className={styles.loading} />
  if (session.data === null || session.data.user.role === 'CUSTOMER') {
    return <Navigate to="/admin/login" replace />
  }
  if (session.data.user.mustChangePassword) return <Navigate to="/admin/password" replace />
  const current = session.data
  const workspace: Workspace = { session: current }
  const atTheList = pathname === '/admin' || pathname === '/admin/'
  const seesOrders =
    current.user.role === 'ADMIN' ||
    (access.data?.permissions.some((permission) => permission.startsWith('orders.read.')) ?? false)
  const row = (icon: SectionIcon, label: string) => (
    <>
      <span className={styles.icon}>{SECTION_ICONS[icon]}</span>
      <span className={styles.label}>{label}</span>
      <span className={styles.chevron}>
        <Chevron />
      </span>
    </>
  )

  return (
    <div className={styles.shell} data-skin="workspace" data-list={atTheList}>
      <aside className={styles.side}>
        <Link to="/admin" className={styles.brand}>
          <img src="/logo.png" alt="obo" height={28} /> <span>{t('admin.title')}</span>
        </Link>
        <nav className={styles.sections} aria-label={t('admin.nav.label')}>
          <ul className={`${styles.group} ${styles.home}`}>
            <li>
              <NavLink to="/admin" end className={styles.row}>
                {row('home', t('admin.nav.home'))}
              </NavLink>
            </li>
          </ul>
          {seesOrders && (
            <ul className={styles.group}>
              <li>
                <NavLink to="/admin/orders" className={styles.row}>
                  {row('orders', t('admin.nav.orders'))}
                </NavLink>
              </li>
            </ul>
          )}
          {current.user.role === 'ADMIN' && (
            <ul className={styles.group}>
              {ADMINISTRATOR_SECTIONS.map((name) => (
                <li key={name}>
                  <NavLink to={`/admin/${name}`} className={styles.row}>
                    {row(name, t(`admin.nav.${name}`))}
                  </NavLink>
                </li>
              ))}
            </ul>
          )}
          <ul className={styles.group}>
            <li>
              <Link to="/" className={styles.row}>
                {row('shop', t('admin.nav.shop'))}
              </Link>
            </li>
          </ul>
        </nav>
      </aside>

      <main id="main-content" className={styles.main}>
        <Outlet context={workspace} />
      </main>
    </div>
  )
}
