import { useState } from 'react'
import { Link, Navigate } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { isOutOfDate, staffErrorMessage } from '../../errors'
import { BackLink } from '../../ui/BackLink'
import { useWorkspace } from '../../workspace'
import { RoleForm } from '../components/RoleForm'
import type { Role } from '../model'
import { useRoles, useSaveRole } from '../queries'
import styles from '../../Workspace.module.css'

/** The roles employees can be given, for the administrator. */
export function RolesPage() {
  const { t } = useI18n()
  const { session } = useWorkspace()
  const administrator = session.user.role === 'ADMIN'
  const roles = useRoles(administrator)
  const save = useSaveRole(session)
  /** The role whose form is open: its id, 'new', or nothing. */
  const [open, setOpen] = useState<string | null>(null)
  /** Said above the list when a form had to be closed because its role changed meanwhile. */
  const [notice, setNotice] = useState<MessageKey | null>(null)

  if (!administrator) return <Navigate to="/admin" replace />

  const close = () => {
    save.reset()
    setOpen(null)
  }
  const form = (role: Role | null) => (
    <RoleForm
      role={role}
      pending={save.isPending}
      error={save.isError ? staffErrorMessage(save.error) : null}
      onCancel={close}
      onSubmit={(draft, review) => {
        setNotice(null)
        save.mutate(
          { role, draft, review },
          {
            onSuccess: close,
            onError: (error) => {
              if (!isOutOfDate(error)) return
              // The form was filled in on a version that is gone: say so and start over.
              setNotice(staffErrorMessage(error))
              close()
            },
          },
        )
      }}
    />
  )

  return (
    <div className={styles.page}>
      <BackLink to="/admin" label={t('admin.title')} toTheSections />
      <div className={styles.head}>
        <h1>{t('admin.roles.title')}</h1>
        {open !== 'new' && (
          <button type="button" className={styles.primary} onClick={() => setOpen('new')}>
            {t('admin.roles.create')}
          </button>
        )}
      </div>
      <p className={styles.lead}>{t('admin.roles.lead')}</p>

      {notice && (
        <p className={styles.error} role="alert">
          {t(notice)}
        </p>
      )}
      {open === 'new' && <div className={styles.card}>{form(null)}</div>}

      {roles.isPending && <Skeleton className={styles.loading} />}
      {roles.isError && !roles.data && <ErrorState onRetry={() => void roles.refetch()} />}
      {roles.data?.length === 0 && open !== 'new' && <EmptyState title={t('admin.roles.empty')} />}
      {roles.data && roles.data.length > 0 && (
        <ul className={styles.list}>
          {roles.data.map((role) => (
            <li
              key={role.id}
              className={styles.card}
              aria-labelledby={`role-${role.id}-${open === role.id ? 'title' : 'name'}`}
              data-muted={!role.active}
            >
              {open === role.id ? (
                form(role)
              ) : (
                <>
                  <div className={styles.cardHead}>
                    <div className={styles.who}>
                      <b id={`role-${role.id}-name`}>{role.name}</b>
                      {!role.active && <span>{t('admin.roles.inactive')}</span>}
                    </div>
                    <div className={styles.actions}>
                      <Link to={`/admin/history/${role.id}`} state="roles" className={styles.link}>
                        {t('admin.history')}
                      </Link>
                      <button
                        type="button"
                        className={styles.secondary}
                        onClick={() => {
                          save.reset()
                          setOpen(role.id)
                        }}
                      >
                        {t('admin.edit')}
                      </button>
                    </div>
                  </div>
                  <ul className={styles.badges}>
                    {role.permissions.length === 0 && (
                      <li data-kind="none">{t('admin.roles.none')}</li>
                    )}
                    {role.permissions.map((permission) => (
                      <li key={permission}>{t(`admin.permission.${permission}`)}</li>
                    ))}
                  </ul>
                </>
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
