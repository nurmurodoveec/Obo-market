import { Link, Navigate, useNavigate } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { AuthForm, Field, field } from '../components/AuthForm'
import { authErrorMessage } from '../errors'
import { useSession, useSignIn } from '../session'

/** Customer sign-in. Staff sign in from their own workspace. */
export function LoginPage() {
  const { t } = useI18n()
  const navigate = useNavigate()
  const session = useSession()
  const signIn = useSignIn()

  if (session.data) return <Navigate to="/" replace />

  return (
    <AuthForm
      title={t('auth.signInTitle')}
      lead={t('auth.signInLead')}
      submitLabel={t('auth.signIn')}
      pending={signIn.isPending}
      error={signIn.isError ? authErrorMessage(signIn.error) : null}
      onSubmit={(data) =>
        signIn.mutate(
          { phone: field(data, 'phone'), password: field(data, 'password') },
          { onSuccess: () => navigate('/', { replace: true }) },
        )
      }
      footer={
        <>
          {t('auth.noAccount')}
          <Link to="/register">{t('auth.register')}</Link>
        </>
      }
    >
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
        autoComplete="current-password"
        maxLength={128}
      />
    </AuthForm>
  )
}
