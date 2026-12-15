import { useState } from 'react'
import { useI18n } from '@/shared/i18n/I18nProvider'
import styles from './OrderNumber.module.css'

/**
 * An order number (`OBO-` and 32 hex digits) set in groups of four so it can be read out or
 * compared by eye, with a button that copies it exactly as the shop knows it.
 */
export function OrderNumber({ number }: { number: string }) {
  const { t } = useI18n()
  const [copied, setCopied] = useState(false)
  const [prefix, digits = ''] = number.split('-')
  const copy = () => {
    void navigator.clipboard
      .writeText(number)
      .then(() => setCopied(true))
      .catch(() => setCopied(false))
  }
  return (
    <div className={styles.number}>
      <strong aria-label={number}>
        <span>{prefix}</span>
        {(digits.match(/.{1,4}/g) ?? []).map((group, index) => (
          <span key={index}>{group}</span>
        ))}
      </strong>
      <button type="button" onClick={copy} aria-live="polite">
        {copied ? t('order.copied') : t('order.copy')}
      </button>
    </div>
  )
}
