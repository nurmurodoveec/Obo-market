import { useEffect, useRef, useState } from 'react'
import { useI18n } from '@/shared/i18n/I18nProvider'
import shared from '../Workspace.module.css'
import styles from './TemporaryPassword.module.css'

interface TemporaryPasswordProps {
  /** Whose password it is. */
  name: string
  password: string
  onClose: () => void
}

/**
 * The one moment a temporary password can be read: right after the API handed it out. It lives
 * in this component's props only — never in a cache, the address bar or storage.
 */
export function TemporaryPassword({ name, password, onClose }: TemporaryPasswordProps) {
  const { t } = useI18n()
  const [copied, setCopied] = useState(false)
  const panel = useRef<HTMLElement>(null)

  // It appears above a long list: bring it to whoever just pressed a button further down.
  useEffect(() => {
    panel.current?.focus()
    panel.current?.scrollIntoView?.({ block: 'nearest' })
  }, [password])

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(password)
      setCopied(true)
    } catch {
      // No clipboard access: the field below can still be selected by hand.
      setCopied(false)
    }
  }

  return (
    <section
      ref={panel}
      tabIndex={-1}
      className={styles.panel}
      aria-labelledby="temporary-password-title"
    >
      <div className={styles.head}>
        <h2 id="temporary-password-title">{t('admin.temporary.title')}</h2>
        <span>{t('admin.temporary.for', { name })}</span>
      </div>
      <label className="visually-hidden" htmlFor="temporary-password">
        {t('admin.temporary.title')}
      </label>
      <input
        id="temporary-password"
        className={styles.value}
        readOnly
        value={password}
        spellCheck={false}
        autoComplete="off"
        onFocus={(event) => event.currentTarget.select()}
      />
      <p className={styles.note}>{t('admin.temporary.note')}</p>
      <div className={shared.actions}>
        <button type="button" className={shared.primary} onClick={() => void copy()}>
          {t('admin.temporary.copy')}
        </button>
        <button type="button" className={shared.secondary} onClick={onClose}>
          {t('admin.close')}
        </button>
        <span role="status" className={styles.copied}>
          {copied ? t('admin.temporary.copied') : ''}
        </span>
      </div>
    </section>
  )
}
