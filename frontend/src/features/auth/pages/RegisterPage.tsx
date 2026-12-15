import { Link, Navigate, useNavigate } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { AuthForm, Field, field } from '../components/AuthForm'
import { authErrorMessage } from '../errors'
import { useRegister, useSession } from '../session'

/** A new customer account. The phone number is the sign-in name; it is not verified by SMS. */
export function RegisterPage() {
  const { t } = useI18n()
  const navigate = useNavigate()
  const session = useSession()
  const register = useRegister()

  if (session.data) return <Navigate to="/" replace />

  return (
    <AuthForm
      title={t('auth.registerTitle')}
      lead={t('auth.registerLead')}
      submitLabel={t('auth.register')}
      pending={register.isPending}
      error={register.isError ? authErrorMessage(register.error) : null}
      onSubmit={(data) =>
        register.mutate(
          {
            displayName: field(data, 'displayName').trim(),
            phone: field(data, 'phone'),
            password: field(data, 'password'),
          },
          { onSuccess: () => navigate('/', { replace: true }) },
        )
      }
      footer={
        <>
          {t('auth.haveAccount')}
          <Link to="/login">{t('auth.signIn')}</Link>
        </>
      }
    >
      <Field
        name="displayName"
        type="text"
        label={t('auth.name')}
        autoComplete="name"
        maxLength={160}
      />
      <Field
        name="phone"
        type="tel"
        label={t('auth.phone')}
        hint={t('auth.phoneHint')}
        autoComplete="tel"
        maxLength={64}
      />
      <Field
        name="password"
        type="password"
        label={t('auth.password')}
        hint={t('auth.passwordHint')}
        autoComplete="new-password"
        minLength={6}
        maxLength={128}
      />
    </AuthForm>
  )
}
