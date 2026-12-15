import { useState } from 'react'
import { Link, Navigate, useNavigate } from 'react-router-dom'
import { AuthForm, Field, field } from '@/features/auth/components/AuthForm'
import { passwordChangeErrorMessage } from '@/features/auth/errors'
import { useChangePassword, useSession } from '@/features/auth/session'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'

/**
 * Changing the password. A customer who signed in with a temporary password is sent here and
 * cannot use the rest of the shop until they have set their own.
 */
export function PasswordPage() {
  const { t } = useI18n()
  const navigate = useNavigate()
  const session = useSession()
  const change = useChangePassword()
  const [problem, setProblem] = useState<MessageKey | null>(null)

  if (session.data === undefined) return null
  if (session.data === null) return <Navigate to="/login" replace />
  const current = session.data
  const temporary = current.user.mustChangePassword

  return (
    <AuthForm
      title={t('account.changePassword')}
      lead={t(temporary ? 'account.password.temporary' : 'account.password.lead')}
      submitLabel={t('account.password.save')}
      pending={change.isPending}
      error={problem ?? (change.isError ? passwordChangeErrorMessage(change.error) : null)}
      onSubmit={(data) => {
        const currentPassword = field(data, 'currentPassword')
        const newPassword = field(data, 'newPassword')
        if (currentPassword === newPassword) {
          setProblem('account.error.samePassword')
          return
        }
        setProblem(null)
        change.mutate(
          { change: { currentPassword, newPassword }, session: current },
          {
            onSuccess: () =>
              navigate('/account', { replace: true, state: { passwordChanged: true } }),
          },
        )
      }}
      footer={!temporary && <Link to="/account">{t('account.title')}</Link>}
    >
      <Field
        name="currentPassword"
        type="password"
        label={t('account.password.current')}
        autoComplete="current-password"
        maxLength={128}
      />
      <Field
        name="newPassword"
        type="password"
        label={t('account.password.new')}
        hint={t('auth.passwordHint')}
        autoComplete="new-password"
        minLength={6}
        maxLength={128}
      />
    </AuthForm>
  )
}
