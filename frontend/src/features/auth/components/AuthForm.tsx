import type { FormEvent, ReactNode } from 'react'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import styles from './AuthForm.module.css'

interface AuthFormProps {
  title: string
  lead: string
  submitLabel: string
  pending: boolean
  /** The failure to show above the button, if the last attempt failed. */
  error: MessageKey | null
  onSubmit: (data: FormData) => void
  children: ReactNode
  footer: ReactNode
}

/** The card shared by the sign-in and registration pages. */
export function AuthForm(props: AuthFormProps) {
  const { t } = useI18n()
  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    props.onSubmit(new FormData(event.currentTarget))
  }
  return (
    <section className={`page ${styles.wrap}`}>
      <form className={styles.card} onSubmit={submit} noValidate={false}>
        <h1>{props.title}</h1>
        <p className={styles.lead}>{props.lead}</p>
        {props.children}
        {props.error && (
          <p className={styles.error} role="alert">
            {t(props.error)}
          </p>
        )}
        <button type="submit" className={styles.submit} disabled={props.pending}>
          {props.pending ? t('auth.submitting') : props.submitLabel}
        </button>
        {props.footer && <p className={styles.footer}>{props.footer}</p>}
      </form>
    </section>
  )
}

interface FieldProps {
  name: string
  label: string
  type: 'text' | 'tel' | 'password'
  autoComplete: string
  hint?: string
  maxLength: number
  minLength?: number
}

export function Field({ name, label, type, autoComplete, hint, maxLength, minLength }: FieldProps) {
  const id = `auth-${name}`
  return (
    <div className={styles.field}>
      <label htmlFor={id}>{label}</label>
      <input
        id={id}
        name={name}
        type={type}
        inputMode={type === 'tel' ? 'tel' : undefined}
        autoComplete={autoComplete}
        maxLength={maxLength}
        minLength={minLength}
        aria-describedby={hint ? `${id}-hint` : undefined}
        required
      />
      {hint && (
        <p id={`${id}-hint`} className={styles.hint}>
          {hint}
        </p>
      )}
    </div>
  )
}

/** Reads a text field of a submitted form; a missing field reads as empty. */
export function field(data: FormData, name: string): string {
  const value = data.get(name)
  return typeof value === 'string' ? value : ''
}
