import { useState, type FormEvent } from 'react'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import type { AccountRole, NewAccount } from '../model'
import { Segmented } from './Segmented'
import shared from '../Workspace.module.css'

interface CreateAccountFormProps {
  pending: boolean
  /** Why the last attempt failed, if it did. */
  error: MessageKey | null
  onSubmit: (account: NewAccount) => void
  onCancel: () => void
}

/** The form for a new employee or customer account. The password is not asked: the API makes one. */
export function CreateAccountForm({ pending, error, onSubmit, onCancel }: CreateAccountFormProps) {
  const { t } = useI18n()
  const [role, setRole] = useState<AccountRole>('EMPLOYEE')

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const text = (name: string) => {
      const value = data.get(name)
      return typeof value === 'string' ? value.trim() : ''
    }
    onSubmit(
      role === 'EMPLOYEE'
        ? { role, displayName: text('displayName'), login: text('login') }
        : { role, displayName: text('displayName'), phone: text('phone') },
    )
  }

  return (
    <form
      className={`${shared.card} ${shared.form}`}
      onSubmit={submit}
      aria-labelledby="create-account-title"
    >
      <h2 id="create-account-title">{t('admin.create.title')}</h2>
      <Segmented
        legend={t('admin.create.kind')}
        name="newAccountRole"
        value={role}
        onChange={setRole}
        options={[
          { value: 'EMPLOYEE', label: t('admin.role.EMPLOYEE') },
          { value: 'CUSTOMER', label: t('admin.role.CUSTOMER') },
        ]}
      />
      <div className={shared.fields}>
        <div className={shared.field}>
          <label htmlFor="new-account-name">{t('auth.name')}</label>
          <input id="new-account-name" name="displayName" maxLength={160} required />
        </div>
        {role === 'EMPLOYEE' ? (
          <div className={shared.field}>
            <label htmlFor="new-account-login">{t('admin.login.login')}</label>
            <input
              id="new-account-login"
              name="login"
              minLength={3}
              maxLength={80}
              autoCapitalize="none"
              autoComplete="off"
              spellCheck={false}
              aria-describedby="new-account-login-hint"
              required
            />
            <p id="new-account-login-hint" className={shared.hint}>
              {t('admin.create.loginHint')}
            </p>
          </div>
        ) : (
          <div className={shared.field}>
            <label htmlFor="new-account-phone">{t('auth.phone')}</label>
            <input
              id="new-account-phone"
              name="phone"
              type="tel"
              inputMode="tel"
              maxLength={40}
              autoComplete="off"
              aria-describedby="new-account-phone-hint"
              required
            />
            <p id="new-account-phone-hint" className={shared.hint}>
              {t('auth.phoneHint')} {t('admin.create.customerNote')}
            </p>
          </div>
        )}
      </div>
      {error && (
        <p className={shared.error} role="alert">
          {t(error)}
        </p>
      )}
      <div className={shared.actions}>
        <button type="submit" className={shared.primary} disabled={pending}>
          {pending ? t('auth.submitting') : t('admin.create.submit')}
        </button>
        <button type="button" className={shared.secondary} onClick={onCancel}>
          {t('admin.cancel')}
        </button>
      </div>
    </form>
  )
}
