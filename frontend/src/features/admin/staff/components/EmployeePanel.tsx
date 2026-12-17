import type { FormEvent } from 'react'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import type { EmployeeChange } from '../api'
import type { Employee, Review, Role } from '../model'
import styles from '../../Workspace.module.css'
import { readReview, ReviewFields } from './ReviewFields'

/** The changes an employee's card offers. Enabling and disabling are one kind of change. */
export type PanelKind = 'profile' | 'roles' | 'disable' | 'enable' | 'reset'

interface EmployeePanelProps {
  employee: Employee
  kind: PanelKind
  /** Every role, for choosing among the active ones; undefined while they are being read. */
  roles: Role[] | undefined
  pending: boolean
  error: MessageKey | null
  onSubmit: (change: EmployeeChange, review: Review) => void
  onCancel: () => void
}

/** One change to one employee: what it needs, what it will do, and the reason for it. */
export function EmployeePanel(props: EmployeePanelProps) {
  const { t } = useI18n()
  const { employee, kind, roles } = props
  const id = `employee-${employee.id}-${kind}`
  const assignable = roles?.filter((role) => role.active)

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const text = (name: string) => {
      const value = data.get(name)
      return typeof value === 'string' ? value : ''
    }
    const change: EmployeeChange =
      kind === 'profile'
        ? { kind, displayName: text('displayName'), login: text('login') }
        : kind === 'roles'
          ? { kind, roleIds: data.getAll('roleIds').filter((role) => typeof role === 'string') }
          : kind === 'reset'
            ? { kind }
            : { kind: 'enabled', enabled: kind === 'enable' }
    props.onSubmit(change, readReview(data))
  }

  return (
    <form
      className={`${styles.form} ${styles.panel}`}
      onSubmit={submit}
      aria-labelledby={`${id}-title`}
    >
      <h3 id={`${id}-title`}>{t(`admin.employees.panel.${kind}`)}</h3>
      {kind === 'profile' && (
        <div className={styles.fields}>
          <div className={styles.field}>
            <label htmlFor={`${id}-name`}>{t('admin.employees.name')}</label>
            <input
              id={`${id}-name`}
              name="displayName"
              maxLength={160}
              defaultValue={employee.displayName}
              required
            />
          </div>
          <div className={styles.field}>
            <label htmlFor={`${id}-login`}>{t('admin.login.login')}</label>
            <input
              id={`${id}-login`}
              name="login"
              minLength={3}
              maxLength={80}
              autoCapitalize="none"
              autoComplete="off"
              spellCheck={false}
              defaultValue={employee.login}
              required
            />
          </div>
        </div>
      )}
      {kind === 'roles' && assignable?.length === 0 && (
        <p className={styles.hint}>{t('admin.employees.noActiveRoles')}</p>
      )}
      {kind === 'roles' && assignable && assignable.length > 0 && (
        <fieldset className={styles.group}>
          <legend className={styles.legend}>{t('admin.roles.title')}</legend>
          {assignable.map((role) => (
            <label key={role.id} className={styles.check}>
              <input
                type="checkbox"
                name="roleIds"
                value={role.id}
                defaultChecked={employee.roles.some((held) => held.id === role.id)}
              />
              <span>{role.name}</span>
            </label>
          ))}
        </fieldset>
      )}
      <p className={styles.warning}>{t(`admin.employees.note.${kind}`)}</p>

      <ReviewFields id={id} />
      {props.error && (
        <p className={styles.error} role="alert">
          {t(props.error)}
        </p>
      )}
      <div className={styles.actions}>
        <button
          type="submit"
          className={styles.primary}
          disabled={props.pending || (kind === 'roles' && !roles)}
        >
          {props.pending ? t('auth.submitting') : t('admin.save')}
        </button>
        <button type="button" className={styles.secondary} onClick={props.onCancel}>
          {t('admin.cancel')}
        </button>
      </div>
    </form>
  )
}
