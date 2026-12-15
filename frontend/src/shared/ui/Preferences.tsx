import { isLang, useI18n } from '@/shared/i18n/I18nProvider'
import { LANGUAGES, LANGUAGE_NAMES } from '@/shared/i18n/messages'
import { useTheme } from '@/shared/theme/ThemeProvider'
import { MoonIcon, SunIcon } from './icons'
import styles from './Preferences.module.css'

/** The two choices a visitor carries everywhere: day or night, and the language. */
export function Preferences({ id }: { id: string }) {
  const { t, lang, setLang } = useI18n()
  const { theme, toggleTheme } = useTheme()
  const themeLabel = t(theme === 'night' ? 'theme.toDay' : 'theme.toNight')
  return (
    <div className={styles.preferences}>
      <button
        type="button"
        className={styles.theme}
        aria-label={themeLabel}
        title={themeLabel}
        onClick={toggleTheme}
      >
        {theme === 'night' ? <SunIcon /> : <MoonIcon />}
      </button>
      <label className="visually-hidden" htmlFor={id}>
        {t('language.label')}
      </label>
      <select
        id={id}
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
    </div>
  )
}
