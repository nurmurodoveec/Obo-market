import { useSignOut } from '@/features/auth/session'
import { isLang, useI18n } from '@/shared/i18n/I18nProvider'
import { LANGUAGES, LANGUAGE_NAMES } from '@/shared/i18n/messages'
import { useTheme } from '@/shared/theme/ThemeProvider'
import { ErrorState, Skeleton } from '@/shared/ui/states'
import { useStaffAccess } from '../queries'
import shared from '../Workspace.module.css'
import { useWorkspace } from '../workspace'
import styles from './AdminHomePage.module.css'

/**
 * The first page of the workspace, and the one about the person using it: who they are here, what
 * they may do, how the workspace looks to them, and the way out.
 */
export function AdminHomePage() {
  const { t, lang, setLang } = useI18n()
  const { theme, toggleTheme } = useTheme()
  const { session } = useWorkspace()
  const access = useStaffAccess(true)
  const signOut = useSignOut()

  return (
    <div className={shared.page}>
      <header className={styles.account}>
        <span className={styles.initial} aria-hidden="true">
          {session.user.displayName.trim().charAt(0).toUpperCase()}
        </span>
        <div>
          <h1>{t('admin.home.hello', { name: session.user.displayName })}</h1>
          <p>{t(`admin.role.${session.user.role}`)}</p>
        </div>
      </header>

      <section className={styles.section} aria-labelledby="admin-access">
        <h2 id="admin-access">{t('admin.home.permissions')}</h2>
        {access.isPending && <Skeleton className={styles.loading} />}
        {access.isError && <ErrorState onRetry={() => void access.refetch()} />}
        {access.data?.headAdministrator && (
          <p className={styles.said}>{t('admin.home.administrator')}</p>
        )}
        {access.data && !access.data.headAdministrator && access.data.permissions.length === 0 && (
          <p className={styles.said}>{t('admin.home.noPermissions')}</p>
        )}
        {access.data && !access.data.headAdministrator && access.data.permissions.length > 0 && (
          <ul className={shared.list}>
            {access.data.permissions.map((permission) => (
              <li key={permission} className={styles.permission}>
                {t(`admin.permission.${permission}`)}
              </li>
            ))}
          </ul>
        )}
      </section>

      <section className={styles.section} aria-labelledby="admin-appearance">
        <h2 id="admin-appearance">{t('admin.home.appearance')}</h2>
        <div className={shared.fields}>
          <div className={shared.field}>
            <label htmlFor="admin-language">{t('language.label')}</label>
            <select
              id="admin-language"
              value={lang}
              onChange={(event) => isLang(event.target.value) && setLang(event.target.value)}
            >
              {LANGUAGES.map((code) => (
                <option key={code} value={code}>
                  {LANGUAGE_NAMES[code]}
                </option>
              ))}
            </select>
          </div>
        </div>
        <label className={shared.check}>
          <input type="checkbox" checked={theme === 'night'} onChange={toggleTheme} />
          {t('admin.home.night')}
        </label>
      </section>

      <button
        type="button"
        className={styles.signOut}
        disabled={signOut.isPending}
        onClick={() => signOut.mutate(session)}
      >
        {t('auth.signOut')}
      </button>

      <p className={styles.note}>{t('admin.home.later')}</p>
    </div>
  )
}
