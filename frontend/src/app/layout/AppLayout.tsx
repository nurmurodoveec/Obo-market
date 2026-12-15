import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Link, Navigate, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom'
import { AccountMenu } from '@/features/auth/components/AccountMenu'
import { useSession } from '@/features/auth/session'
import { CartLink } from '@/features/cart/components/CartLink'
import { useI18n, isLang } from '@/shared/i18n/I18nProvider'
import { LANGUAGES, LANGUAGE_NAMES } from '@/shared/i18n/messages'
import { useTheme } from '@/shared/theme/ThemeProvider'
import { MoonIcon, SunIcon } from '@/shared/ui/icons'
import styles from './AppLayout.module.css'

const PASSWORD_PAGE = '/account/password'
/** Staff replace a temporary password in their own workspace. */
const STAFF_PASSWORD_PAGE = '/admin/password'

/** Header, page outlet and footer shared by every customer page. */
export function AppLayout() {
  const { t, lang, setLang } = useI18n()
  const { theme, toggleTheme } = useTheme()
  const navigate = useNavigate()
  const location = useLocation()
  const session = useSession()
  // Until a temporary password is replaced the API refuses everything else, so the shop does too.
  const passwordPage = session.data?.user.role === 'CUSTOMER' ? PASSWORD_PAGE : STAFF_PASSWORD_PAGE
  const mustSetPassword =
    session.data?.user.mustChangePassword === true && location.pathname !== passwordPage
  const [search, setSearch] = useState('')
  const header = useRef<HTMLElement>(null)

  // The home hero runs under the floating header, so pages can read the header's real height.
  useEffect(() => {
    const element = header.current
    if (!element || typeof ResizeObserver === 'undefined') return
    const observer = new ResizeObserver(() => {
      document.documentElement.style.setProperty(
        '--header-height',
        `${Math.ceil(element.getBoundingClientRect().height)}px`,
      )
    })
    observer.observe(element)
    return () => observer.disconnect()
  }, [])

  const submitSearch = (event: FormEvent) => {
    event.preventDefault()
    const query = search.trim()
    navigate(query ? `/catalog?q=${encodeURIComponent(query)}` : '/catalog')
  }
  const themeLabel = t(theme === 'night' ? 'theme.toDay' : 'theme.toNight')

  return (
    <div className={styles.shell}>
      <header ref={header} className={styles.header}>
        <div className={styles.bar}>
          <Link to="/" className={styles.logo} aria-label="obo — obo.markets">
            <img src="/logo.png" alt="obo" height={34} />
          </Link>
          <NavLink to="/catalog" className={styles.catalogLink}>
            {t('nav.catalog')}
          </NavLink>
          <form className={styles.search} role="search" onSubmit={submitSearch}>
            <label className="visually-hidden" htmlFor="header-search">
              {t('search.submit')}
            </label>
            <input
              id="header-search"
              type="search"
              value={search}
              maxLength={200}
              placeholder={t('search.placeholder')}
              onChange={(event) => setSearch(event.target.value)}
            />
          </form>
          <button
            type="button"
            className={styles.control}
            aria-label={themeLabel}
            title={themeLabel}
            onClick={toggleTheme}
          >
            {theme === 'night' ? <SunIcon /> : <MoonIcon />}
          </button>
          <label className="visually-hidden" htmlFor="language">
            {t('language.label')}
          </label>
          <select
            id="language"
            className={styles.language}
            value={lang}
            onChange={(event) => isLang(event.target.value) && setLang(event.target.value)}
          >
            {LANGUAGES.map((code) => (
              <option key={code} value={code}>
                {LANGUAGE_NAMES[code]}
              </option>
            ))}
          </select>
          <AccountMenu />
          <span className={styles.cart}>
            <CartLink />
          </span>
        </div>
      </header>

      <main id="main-content" className={styles.main}>
        {mustSetPassword ? <Navigate to={passwordPage} replace /> : <Outlet />}
      </main>

      <footer className={styles.footer}>
        <div className={`page ${styles.footerInner}`}>
          <img src="/logo.png" alt="obo" height={40} />
          <nav aria-label={t('nav.main')}>
            <Link to="/">{t('nav.home')}</Link>
            <Link to="/catalog">{t('nav.catalog')}</Link>
          </nav>
          <p>© 2026 obo.markets</p>
        </div>
      </footer>
    </div>
  )
}
