import { useState } from 'react'
import { Link, Navigate, useLocation, useParams } from 'react-router-dom'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { ErrorState, Skeleton } from '@/shared/ui/states'
import { readFrom } from '../../catalog/outcome'
import { isAboutThePhone, profileErrorMessage } from '../../errors'
import { BackLink } from '../../ui/BackLink'
import shared from '../../Workspace.module.css'
import { useWorkspace } from '../../workspace'
import { CustomerProfileForm } from '../CustomerProfileForm'
import { useChangeCustomerProfile, useCustomerProfile } from '../queries'

const ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

/**
 * One customer's profile for the administrator: the name the shop knows them by and the phone
 * number they sign in with. The address names the profile, as the API does; the page is reached
 * from the customer's row in the list of accounts and leads back to the list as it was.
 */
export function CustomerProfilePage() {
  const { t } = useI18n()
  const { session } = useWorkspace()
  const { customerId = '' } = useParams()
  const { state } = useLocation()
  const allowed = session.user.role === 'ADMIN' && ID.test(customerId)
  const profile = useCustomerProfile(customerId, allowed)
  const save = useChangeCustomerProfile(session)
  /** What was just done, to say so. */
  const [done, setDone] = useState<MessageKey | null>(null)

  if (!allowed) return <Navigate to="/admin" replace />

  const from = readFrom(state)
  const accounts = `/admin/accounts${from}`
  const stored = profile.data

  return (
    <div className={shared.page}>
      <BackLink to={accounts} label={t('admin.nav.accounts')} />
      <div className={shared.head}>
        <h1>{t('admin.customer.title')}</h1>
      </div>
      <p className={shared.lead}>{t('admin.customer.lead')}</p>

      {done && (
        <p className={shared.status} role="status">
          {t(done)}
        </p>
      )}
      {profile.isError &&
        !stored &&
        (profile.error instanceof ApiError && profile.error.status === 404 ? (
          <p className={shared.error} role="alert">
            {t('admin.customer.none')}
          </p>
        ) : (
          <ErrorState onRetry={() => void profile.refetch()} />
        ))}
      {profile.isPending && <Skeleton className={shared.loading} />}

      {stored && (
        <>
          {/* Made anew with every version: a saved or re-read profile starts the form over. */}
          <CustomerProfileForm
            key={stored.version}
            profile={stored}
            pending={save.isPending}
            refusal={
              save.isError
                ? {
                    message: profileErrorMessage(save.error),
                    aboutThePhone: isAboutThePhone(save.error),
                  }
                : null
            }
            cancelTo={accounts}
            onEdit={() => {
              if (save.isError) save.reset()
            }}
            onSubmit={(change) => {
              setDone(null)
              save.mutate(
                { stored, change },
                {
                  onSuccess: (saved) =>
                    setDone(
                      saved.phone === stored.phone
                        ? 'admin.customer.saved'
                        : 'admin.customer.savedSignedOut',
                    ),
                },
              )
            }}
          />
          <div className={shared.rows}>
            <Link
              className={shared.rowAction}
              to={`/admin/accounts/${stored.customerId}/prices`}
              state={{ from }}
            >
              {t('admin.prices.open')}
            </Link>
          </div>
        </>
      )}
    </div>
  )
}
