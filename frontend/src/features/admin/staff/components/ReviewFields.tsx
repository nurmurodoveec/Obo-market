import { useI18n } from '@/shared/i18n/I18nProvider'
import type { Review } from '../model'
import styles from '../../Workspace.module.css'

/** Reads what {@link ReviewFields} collected from the form they are in. */
export function readReview(data: FormData): Review {
  const reason = data.get('reason')
  return { reason: typeof reason === 'string' ? reason : '' }
}

/**
 * The two things every change to who may do what needs: why, and a deliberate yes. The browser
 * does not submit the form without both.
 */
export function ReviewFields({ id }: { id: string }) {
  const { t } = useI18n()
  return (
    <div className={styles.fields}>
      <div className={styles.field}>
        <label htmlFor={`${id}-reason`}>{t('admin.review.reason')}</label>
        <textarea
          id={`${id}-reason`}
          name="reason"
          maxLength={2000}
          aria-describedby={`${id}-reason-hint`}
          required
        />
        <p id={`${id}-reason-hint`} className={styles.hint}>
          {t('admin.review.reasonHint')}
        </p>
      </div>
      <label className={styles.check}>
        <input type="checkbox" name="confirmed" required />
        <span>{t('admin.review.confirm')}</span>
      </label>
    </div>
  )
}
