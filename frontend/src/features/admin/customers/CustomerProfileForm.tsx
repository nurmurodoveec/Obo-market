import { useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { formatPhone, readPhone } from '@/shared/lib/phone'
import { readReview, ReviewFields } from '../staff/components/ReviewFields'
import shared from '../Workspace.module.css'
import type { CustomerProfile, ProfileChange } from './model'

interface CustomerProfileFormProps {
  /** The profile as stored; the form starts from it and is made anew when it changes. */
  profile: CustomerProfile
  pending: boolean
  /** Why the API refused the last attempt, and whether that is about the phone number. */
  refusal: { message: MessageKey; aboutThePhone: boolean } | null
  /** Where giving up leads. */
  cancelTo: string
  /** The name or the number was typed in: what was refused is no longer what the form holds. */
  onEdit: () => void
  onSubmit: (change: ProfileChange) => void
}

/**
 * A customer's name and phone number, to correct. Says before saving what a new number does (it
 * signs the customer out everywhere), and sends nothing that changes nothing or that the API would
 * refuse anyway.
 */
export function CustomerProfileForm(props: CustomerProfileFormProps) {
  const { t } = useI18n()
  const { profile, refusal } = props
  const [name, setName] = useState(profile.displayName)
  const [phone, setPhone] = useState(formatPhone(profile.phone))
  /** What is wrong with what was typed, found on the way to sending it. */
  const [problem, setProblem] = useState<'name' | 'phone' | null>(null)

  const read = readPhone(phone)
  const phoneChanges = read !== null && read !== profile.phone
  // A number that cannot be read counts as a change: saving then says what is wrong with it.
  const changed = name.trim() !== profile.displayName || read !== profile.phone
  /** What to say beside the number: what is wrong with it as typed, or why the API refused it. */
  const phoneProblem: MessageKey | null =
    problem === 'phone'
      ? 'admin.customer.problem.phone'
      : refusal?.aboutThePhone
        ? refusal.message
        : null

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (name.trim() === '') return setProblem('name')
    if (read === null) return setProblem('phone')
    setProblem(null)
    const { reason } = readReview(new FormData(event.currentTarget))
    props.onSubmit({ displayName: name.trim(), phone: read, reason: reason.trim() })
  }

  return (
    <form className={shared.form} onSubmit={submit} aria-label={t('admin.customer.title')}>
      <div className={shared.fields}>
        <div className={shared.field}>
          <label htmlFor="profile-name">{t('admin.customer.name')}</label>
          <input
            id="profile-name"
            maxLength={160}
            autoComplete="off"
            value={name}
            onChange={(event) => {
              setName(event.target.value)
              setProblem(null)
              props.onEdit()
            }}
            aria-invalid={problem === 'name'}
            aria-describedby={problem === 'name' ? 'profile-name-problem' : undefined}
          />
          {problem === 'name' && (
            <p id="profile-name-problem" className={shared.problem}>
              {t('admin.customer.problem.name')}
            </p>
          )}
        </div>
        <div className={shared.field}>
          <label htmlFor="profile-phone">{t('admin.customer.phone')}</label>
          <input
            id="profile-phone"
            type="tel"
            inputMode="tel"
            maxLength={64}
            autoComplete="off"
            value={phone}
            onChange={(event) => {
              setPhone(event.target.value)
              setProblem(null)
              props.onEdit()
            }}
            aria-invalid={phoneProblem !== null}
            aria-describedby={`profile-phone-hint${phoneProblem ? ' profile-phone-problem' : ''}`}
          />
          {phoneProblem && (
            <p id="profile-phone-problem" className={shared.problem} role="alert">
              {t(phoneProblem)}
            </p>
          )}
        </div>
      </div>
      <p id="profile-phone-hint" className={shared.hint}>
        {t('admin.customer.phoneHint')}
      </p>
      {phoneChanges && <p className={shared.warning}>{t('admin.customer.phoneChanges')}</p>}

      <ReviewFields id="profile" />
      {refusal && !refusal.aboutThePhone && (
        <p className={shared.error} role="alert">
          {t(refusal.message)}
        </p>
      )}
      {!changed && <p className={shared.hint}>{t('admin.customer.unchanged')}</p>}
      <div className={shared.bar}>
        <button type="submit" className={shared.primary} disabled={!changed || props.pending}>
          {props.pending ? t('auth.submitting') : t('admin.save')}
        </button>
        <Link to={props.cancelTo} className={shared.secondary}>
          {t('admin.cancel')}
        </Link>
      </div>
    </form>
  )
}
