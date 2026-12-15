import { useState } from 'react'
import { Link, Navigate, useNavigate } from 'react-router-dom'
import { AuthForm, Field, field } from '@/features/auth/components/AuthForm'
import { useSession, useSignOut } from '@/features/auth/session'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { EmptyState, Skeleton } from '@/shared/ui/states'
import { Segmented } from '../components/Segmented'
import { staffSignInErrorMessage } from '../errors'
import { useStaffSignIn } from '../queries'
import styles from './AdminLoginPage.module.css'

type StaffRole = 'EMPLOYEE' | 'ADMIN'

/** Sign-in for employees and the administrator. Customers sign in from the shop. */
export function AdminLoginPage() {
  const { t } = useI18n()
  const navigate = useNavigate()
  const session = useSession()
  const signIn = useStaffSignIn()
  const signOut = useSignOut()
  const [role, setRole] = useState<StaffRole>('EMPLOYEE')

  if (session.data === undefined) return <Skeleton className={styles.loading} />
  if (session.data?.user.role === 'CUSTOMER') {
    const customer = session.data
    return (
      <EmptyState
        title={t('admin.login.customer')}
        action={
          <div className={styles.choices}>
            <Link to="/" className={styles.choice}>
              {t('admin.nav.shop')}
            </Link>
            <button
              type="button"
              className={styles.choice}
              disabled={signOut.isPending}
              onClick={() => signOut.mutate(customer)}
            >
              {t('auth.signOut')}
            </button>
          </div>
        }
      />
    )
  }
  // The workspace itself sends someone with a temporary password on to replace it.
  if (session.data) return <Navigate to="/admin" replace />

  return (
    <AuthForm
      title={t('admin.login.title')}
      lead={t('admin.login.lead')}
      submitLabel={t('auth.signIn')}
      pending={signIn.isPending}
      error={signIn.isError ? staffSignInErrorMessage(signIn.error) : null}
      onSubmit={(data) =>
        signIn.mutate(
          { role, login: field(data, 'login'), password: field(data, 'password') },
          { onSuccess: () => navigate('/admin', { replace: true }) },
        )
      }
      footer={null}
    >
      <Segmented
        legend={t('admin.login.as')}
        name="role"
        value={role}
        onChange={setRole}
        options={[
          { value: 'EMPLOYEE', label: t('admin.role.EMPLOYEE') },
          { value: 'ADMIN', label: t('admin.role.ADMIN') },
        ]}
      />
      <Field
        name="login"
        type="text"
        label={t('admin.login.login')}
        autoComplete="username"
        maxLength={80}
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
