import { useState, type FormEvent } from 'react'
import { Link, Navigate, useSearchParams } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { TemporaryPassword } from '../../components/TemporaryPassword'
import { isOutOfDate, staffErrorMessage } from '../../errors'
import { BackLink } from '../../ui/BackLink'
import { useWorkspace } from '../../workspace'
import { EmployeePanel, type PanelKind } from '../components/EmployeePanel'
import { readReview, ReviewFields } from '../components/ReviewFields'
import type { Employee } from '../model'
import { useChangeEmployee, useCreateEmployee, useEmployees, useRoles } from '../queries'
import styles from '../../Workspace.module.css'

/** The changes offered for an employee, in the order of the buttons. */
const kindsFor = (employee: Employee): PanelKind[] => [
  'profile',
  'roles',
  employee.enabled ? 'disable' : 'enable',
  'reset',
]

/** Employees and what each of them may do, for the administrator. */
export function EmployeesPage() {
  const { t } = useI18n()
  const { session } = useWorkspace()
  const administrator = session.user.role === 'ADMIN'
  const [params, setParams] = useSearchParams()
  const query = (params.get('q') ?? '').trim().slice(0, 100)
  const page = Math.max(1, Math.trunc(Number(params.get('page'))) || 1)
  const employees = useEmployees(query, page, administrator)
  const [open, setOpen] = useState<{ id: string; kind: PanelKind } | null>(null)
  // Roles are needed only once somebody is about to be given some.
  const roles = useRoles(administrator && open?.kind === 'roles')
  const create = useCreateEmployee(session)
  const change = useChangeEmployee(session)
  const [creating, setCreating] = useState(false)
  const [notice, setNotice] = useState<MessageKey | null>(null)
  const [handedOut, setHandedOut] = useState<{ name: string; password: string } | null>(null)

  if (!administrator) return <Navigate to="/admin" replace />

  const show = (next: { q?: string; page?: number }) => {
    const search = new URLSearchParams()
    const text = (next.q ?? query).trim()
    if (text) search.set('q', text)
    if ((next.page ?? 1) > 1) search.set('page', String(next.page))
    setParams(search)
  }
  const search = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const text = new FormData(event.currentTarget).get('q')
    show({ q: typeof text === 'string' ? text : '' })
  }
  const closePanel = () => {
    change.reset()
    setOpen(null)
  }
  const createEmployee = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const text = (name: string) => {
      const value = data.get(name)
      return typeof value === 'string' ? value : ''
    }
    create.mutate(
      {
        employee: { displayName: text('displayName'), login: text('login') },
        review: readReview(data),
      },
      {
        onSuccess: (created) => {
          setHandedOut({ name: created.item.displayName, password: created.temporaryPassword })
          setCreating(false)
        },
      },
    )
  }

  const list = employees.data
  return (
    <div className={styles.page}>
      <BackLink to="/admin" label={t('admin.title')} toTheSections />
      <div className={styles.head}>
        <h1>{t('admin.employees.title')}</h1>
        {!creating && (
          <button type="button" className={styles.primary} onClick={() => setCreating(true)}>
            {t('admin.employees.create')}
          </button>
        )}
      </div>

      {handedOut && (
        <TemporaryPassword
          name={handedOut.name}
          password={handedOut.password}
          onClose={() => setHandedOut(null)}
        />
      )}
      {notice && (
        <p className={styles.error} role="alert">
          {t(notice)}
        </p>
      )}

      {creating && (
        <form
          className={`${styles.card} ${styles.form}`}
          onSubmit={createEmployee}
          aria-labelledby="new-employee-title"
        >
          <h2 id="new-employee-title">{t('admin.employees.new')}</h2>
          <div className={styles.fields}>
            <div className={styles.field}>
              <label htmlFor="new-employee-name">{t('admin.employees.name')}</label>
              <input id="new-employee-name" name="displayName" maxLength={160} required />
            </div>
            <div className={styles.field}>
              <label htmlFor="new-employee-login">{t('admin.login.login')}</label>
              <input
                id="new-employee-login"
                name="login"
                minLength={3}
                maxLength={80}
                autoCapitalize="none"
                autoComplete="off"
                spellCheck={false}
                aria-describedby="new-employee-login-hint"
                required
              />
              <p id="new-employee-login-hint" className={styles.hint}>
                {t('admin.create.loginHint')}
              </p>
            </div>
          </div>
          <p className={styles.hint}>{t('admin.employees.newNote')}</p>
          <ReviewFields id="new-employee" />
          {create.isError && (
            <p className={styles.error} role="alert">
              {t(staffErrorMessage(create.error))}
            </p>
          )}
          <div className={styles.actions}>
            <button type="submit" className={styles.primary} disabled={create.isPending}>
              {create.isPending ? t('auth.submitting') : t('admin.create.submit')}
            </button>
            <button
              type="button"
              className={styles.secondary}
              onClick={() => {
                create.reset()
                setCreating(false)
              }}
            >
              {t('admin.cancel')}
            </button>
          </div>
        </form>
      )}

      {/* Keyed by the query so the field follows the address bar, back button included. */}
      <form key={query} className={styles.search} role="search" onSubmit={search}>
        <label className="visually-hidden" htmlFor="employees-search">
          {t('admin.employees.search')}
        </label>
        <input
          id="employees-search"
          name="q"
          type="search"
          maxLength={100}
          defaultValue={query}
          placeholder={t('admin.employees.search')}
        />
        <button type="submit">{t('search.submit')}</button>
      </form>

      {employees.isPending && <Skeleton className={styles.loading} />}
      {employees.isError && !list && <ErrorState onRetry={() => void employees.refetch()} />}
      {list && (
        <>
          <p className={styles.count} aria-live="polite">
            {t('admin.employees.count', { count: list.pagination.total })}
          </p>
          {list.items.length === 0 ? (
            <EmptyState title={t('admin.employees.empty')} />
          ) : (
            <ul className={styles.list}>
              {list.items.map((employee) => (
                <li
                  key={employee.id}
                  className={styles.card}
                  aria-labelledby={`employee-${employee.id}-name`}
                  data-muted={!employee.enabled}
                >
                  <div className={styles.cardHead}>
                    <div className={styles.who}>
                      <b id={`employee-${employee.id}-name`}>{employee.displayName}</b>
                      <span>{employee.login}</span>
                    </div>
                    <Link
                      to={`/admin/history/${employee.id}`}
                      state="employees"
                      className={styles.link}
                    >
                      {t('admin.history')}
                    </Link>
                  </div>
                  <ul className={styles.badges}>
                    {employee.roles.length === 0 && (
                      <li data-kind="none">{t('admin.employees.noRoles')}</li>
                    )}
                    {employee.roles.map((role) => (
                      <li key={role.id} data-kind={role.active ? undefined : 'off'}>
                        {role.name}
                        {!role.active && ` · ${t('admin.roles.inactive')}`}
                      </li>
                    ))}
                    {!employee.enabled && (
                      <li data-kind="off">{t('admin.accounts.badge.disabled')}</li>
                    )}
                    {employee.mustChangePassword && <li>{t('admin.accounts.badge.temporary')}</li>}
                  </ul>
                  {open?.id === employee.id ? (
                    <EmployeePanel
                      employee={employee}
                      kind={open.kind}
                      roles={roles.data}
                      pending={change.isPending}
                      error={change.isError ? staffErrorMessage(change.error) : null}
                      onCancel={closePanel}
                      onSubmit={(wanted, review) => {
                        setNotice(null)
                        change.mutate(
                          { employee, change: wanted, review },
                          {
                            onSuccess: (result) => {
                              if (result.temporaryPassword) {
                                setHandedOut({
                                  name: result.item.displayName,
                                  password: result.temporaryPassword,
                                })
                              }
                              closePanel()
                            },
                            onError: (error) => {
                              if (!isOutOfDate(error)) return
                              setNotice(staffErrorMessage(error))
                              closePanel()
                            },
                          },
                        )
                      }}
                    />
                  ) : (
                    <div className={styles.actions}>
                      {kindsFor(employee).map((kind) => (
                        <button
                          key={kind}
                          type="button"
                          className={styles.secondary}
                          onClick={() => {
                            change.reset()
                            setNotice(null)
                            setOpen({ id: employee.id, kind })
                          }}
                        >
                          {t(`admin.employees.action.${kind}`)}
                        </button>
                      ))}
                    </div>
                  )}
                </li>
              ))}
            </ul>
          )}
          {list.pagination.totalPages > 1 && (
            <nav className={styles.pagination} aria-label={t('catalog.pagination')}>
              <button type="button" disabled={page <= 1} onClick={() => show({ page: page - 1 })}>
                {t('catalog.previous')}
              </button>
              <span>
                {page} / {list.pagination.totalPages}
              </span>
              <button
                type="button"
                disabled={page >= list.pagination.totalPages}
                onClick={() => show({ page: page + 1 })}
              >
                {t('catalog.next')}
              </button>
            </nav>
          )}
        </>
      )}
    </div>
  )
}
