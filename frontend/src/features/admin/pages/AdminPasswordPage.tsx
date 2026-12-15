import { useState } from 'react'
import { Link, Navigate, useNavigate } from 'react-router-dom'
import { AuthForm, Field, field } from '@/features/auth/components/AuthForm'
import { useChangePassword, useSession } from '@/features/auth/session'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { staffPasswordErrorMessage } from '../errors'

/** The shortest password the API accepts from staff. */
const STAFF_PASSWORD_MIN = 12

/**
 * Where staff replace their password. Someone who signed in with a temporary password is sent
 * here by the workspace and cannot open anything else first.
 */
export function AdminPasswordPage() {
  const { t } = useI18n()
  const navigate = useNavigate()
  const session = useSession()
  const change = useChangePassword()
  const [problem, setProblem] = useState<MessageKey | null>(null)

  if (session.data === undefined) return null
  if (session.data === null || session.data.user.role === 'CUSTOMER') {
    return <Navigate to="/admin/login" replace />
  }
  const current = session.data
  const temporary = current.user.mustChangePassword

  return (
    <AuthForm
      title={t('account.changePassword')}
      lead={t(temporary ? 'account.password.temporary' : 'account.password.lead')}
      submitLabel={t('account.password.save')}
      pending={change.isPending}
      error={problem ?? (change.isError ? staffPasswordErrorMessage(change.error) : null)}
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
          { onSuccess: () => navigate('/admin', { replace: true }) },
        )
      }}
      footer={!temporary && <Link to="/admin">{t('admin.title')}</Link>}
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
        hint={t('admin.password.hint')}
        autoComplete="new-password"
        minLength={STAFF_PASSWORD_MIN}
        maxLength={128}
      />
    </AuthForm>
  )
}
