import type { ReactNode } from 'react'
import { useI18n } from '@/shared/i18n/I18nProvider'
import styles from './states.module.css'

export function Skeleton({ className }: { className?: string }) {
  return (
    <span className={[styles.skeleton, className].filter(Boolean).join(' ')} aria-hidden="true" />
  )
}

export function ErrorState({ onRetry }: { onRetry?: () => void }) {
  const { t } = useI18n()
  return (
    <div className={styles.state} role="alert">
      <p>{t('state.error')}</p>
      {onRetry && (
        <button type="button" className={styles.button} onClick={onRetry}>
          {t('state.retry')}
        </button>
      )}
    </div>
  )
}

export function EmptyState({ title, action }: { title: string; action?: ReactNode }) {
  return (
    <div className={styles.state}>
      <p>{title}</p>
      {action}
    </div>
  )
}
