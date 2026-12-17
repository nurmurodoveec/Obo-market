import type { FormEvent } from 'react'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { PERMISSIONS } from '../../model'
import type { RoleDraft } from '../api'
import { PERMISSION_GROUPS, type Review, type Role } from '../model'
import styles from '../../Workspace.module.css'
import { readReview, ReviewFields } from './ReviewFields'

interface RoleFormProps {
  /** The role being edited; null for a new one. */
  role: Role | null
  pending: boolean
  error: MessageKey | null
  onSubmit: (draft: RoleDraft, review: Review) => void
  onCancel: () => void
}

/** A role's name, state and permissions, with the reason for the change. */
export function RoleForm({ role, pending, error, onSubmit, onCancel }: RoleFormProps) {
  const { t } = useI18n()
  const id = role ? `role-${role.id}` : 'role-new'

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const chosen = new Set(data.getAll('permissions'))
    const name = data.get('name')
    onSubmit(
      {
        name: typeof name === 'string' ? name : '',
        permissions: PERMISSIONS.filter((permission) => chosen.has(permission)),
        // A new role is always active; the API has no say about that either.
        active: role ? data.get('active') === 'on' : true,
      },
      readReview(data),
    )
  }

  return (
    <form className={styles.form} onSubmit={submit} aria-labelledby={`${id}-title`}>
      <h2 id={`${id}-title`}>{t(role ? 'admin.roles.editTitle' : 'admin.roles.new')}</h2>
      <div className={styles.fields}>
        <div className={styles.field}>
          <label htmlFor={`${id}-name`}>{t('admin.roles.name')}</label>
          <input id={`${id}-name`} name="name" maxLength={120} defaultValue={role?.name} required />
        </div>
      </div>

      <div className={styles.groups} role="group" aria-label={t('admin.roles.permissions')}>
        {PERMISSION_GROUPS.map((group) => (
          <fieldset key={group.key} className={styles.group}>
            <legend className={styles.legend}>{t(`admin.group.${group.key}`)}</legend>
            {group.permissions.map((permission) => (
              <label key={permission} className={styles.check}>
                <input
                  type="checkbox"
                  name="permissions"
                  value={permission}
                  defaultChecked={role?.permissions.includes(permission)}
                />
                <span>{t(`admin.permission.${permission}`)}</span>
              </label>
            ))}
          </fieldset>
        ))}
      </div>

      {role && (
        <div className={styles.group}>
          <label className={styles.check}>
            <input type="checkbox" name="active" defaultChecked={role.active} />
            <span>{t('admin.roles.active')}</span>
          </label>
          <p className={styles.hint}>{t('admin.roles.activeHint')}</p>
        </div>
      )}
      {role && <p className={styles.warning}>{t('admin.roles.warning')}</p>}

      <ReviewFields id={id} />
      {error && (
        <p className={styles.error} role="alert">
          {t(error)}
        </p>
      )}
      <div className={styles.actions}>
        <button type="submit" className={styles.primary} disabled={pending}>
          {pending ? t('auth.submitting') : t('admin.save')}
        </button>
        <button type="button" className={styles.secondary} onClick={onCancel}>
          {t('admin.cancel')}
        </button>
      </div>
    </form>
  )
}
