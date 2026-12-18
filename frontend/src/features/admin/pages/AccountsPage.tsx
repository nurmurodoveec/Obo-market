import { useState, type FormEvent } from 'react'
import { Navigate, useLocation, useSearchParams } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { AccountRow } from '../components/AccountRow'
import { CreateAccountForm } from '../components/CreateAccountForm'
import { Segmented } from '../components/Segmented'
import { TemporaryPassword } from '../components/TemporaryPassword'
import { adminErrorMessage } from '../errors'
import {
  ACCOUNT_ROLES,
  ACCOUNT_SORTS,
  CUSTOMER_TYPES,
  normalizeFilter,
  type Account,
  type AccountFilter,
} from '../model'
import { useAccounts, useChangeAccount, useCreateAccount, type AccountChange } from '../queries'
import { useWorkspace } from '../workspace'
import { BackLink } from '../ui/BackLink'
import shared from '../Workspace.module.css'

const oneOf = <T extends string>(values: readonly T[], value: string | null): T | null =>
  values.find((candidate) => candidate === value) ?? null

/** The filter lives in the address bar, so a list can be reloaded, bookmarked and sent on. */
function readFilter(params: URLSearchParams): AccountFilter {
  return normalizeFilter({
    role: oneOf(ACCOUNT_ROLES, params.get('role')),
    customerType: oneOf(CUSTOMER_TYPES, params.get('type')),
    sort: oneOf(ACCOUNT_SORTS, params.get('sort')) ?? 'NEWEST',
    query: params.get('q') ?? '',
    page: Number(params.get('page')),
  })
}

function writeFilter(filter: AccountFilter): URLSearchParams {
  const { role, customerType, sort, query, page } = normalizeFilter(filter)
  const params = new URLSearchParams()
  if (role) params.set('role', role)
  if (customerType) params.set('type', customerType)
  if (sort !== 'NEWEST') params.set('sort', sort)
  if (query) params.set('q', query)
  if (page > 1) params.set('page', String(page))
  return params
}

/** Customer and employee accounts, for the administrator. */
export function AccountsPage() {
  const { t } = useI18n()
  const { session } = useWorkspace()
  const [params, setParams] = useSearchParams()
  const { search: place } = useLocation()
  const filter = readFilter(params)
  const administrator = session.user.role === 'ADMIN'
  const accounts = useAccounts(filter, administrator)
  const create = useCreateAccount(session)
  const change = useChangeAccount(session)
  const [creating, setCreating] = useState(false)
  // One account is open at a time: a long list stays a list of names.
  const [opened, setOpened] = useState<string | null>(null)
  const [asking, setAsking] = useState<{ id: string; change: AccountChange } | null>(null)
  const [failure, setFailure] = useState<{ id: string; message: MessageKey } | null>(null)
  const [handedOut, setHandedOut] = useState<{ name: string; password: string } | null>(null)

  if (!administrator) return <Navigate to="/admin" replace />

  const show = (patch: Partial<AccountFilter>) =>
    setParams(writeFilter({ ...filter, page: 1, ...patch }))
  const search = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const query = new FormData(event.currentTarget).get('q')
    show({ query: typeof query === 'string' ? query : '' })
  }
  const toggle = (id: string) => {
    setAsking(null)
    setFailure(null)
    setOpened((current) => (current === id ? null : id))
  }
  const confirm = (account: Account, wanted: AccountChange) => {
    setFailure(null)
    change.mutate(
      { account, change: wanted },
      {
        onSuccess: (result) => {
          if ('temporaryPassword' in result) {
            setHandedOut({ name: account.displayName, password: result.temporaryPassword })
          }
        },
        onError: (error) => setFailure({ id: account.id, message: adminErrorMessage(error) }),
        onSettled: () => setAsking(null),
      },
    )
  }

  const page = accounts.data
  return (
    <div className={shared.page}>
      <BackLink to="/admin" label={t('admin.title')} toTheSections />
      <div className={shared.head}>
        <h1>{t('admin.accounts.title')}</h1>
        {!creating && (
          <button type="button" className={shared.primary} onClick={() => setCreating(true)}>
            {t('admin.create.open')}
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

      {creating && (
        <CreateAccountForm
          pending={create.isPending}
          error={create.isError ? adminErrorMessage(create.error) : null}
          onCancel={() => {
            create.reset()
            setCreating(false)
          }}
          onSubmit={(account) =>
            create.mutate(account, {
              onSuccess: (created) => {
                setHandedOut({
                  name: created.account.displayName,
                  password: created.temporaryPassword,
                })
                setCreating(false)
              },
            })
          }
        />
      )}

      <section className={shared.filters} aria-label={t('admin.accounts.filters')}>
        {/* Keyed by the query so the field follows the address bar, back button included. */}
        <form key={filter.query} className={shared.search} role="search" onSubmit={search}>
          <label className="visually-hidden" htmlFor="accounts-search">
            {t('admin.accounts.search')}
          </label>
          <input
            id="accounts-search"
            name="q"
            type="search"
            maxLength={100}
            defaultValue={filter.query}
            placeholder={t('admin.accounts.search')}
          />
          <button type="submit">{t('search.submit')}</button>
        </form>
        <Segmented
          legend={t('admin.accounts.filter.role')}
          name="role"
          value={filter.role ?? 'all'}
          onChange={(role) => show({ role: role === 'all' ? null : role })}
          options={[
            { value: 'all', label: t('admin.accounts.role.all') },
            { value: 'CUSTOMER', label: t('admin.accounts.role.CUSTOMER') },
            { value: 'EMPLOYEE', label: t('admin.accounts.role.EMPLOYEE') },
          ]}
        />
        {filter.role && (
          <div className={shared.fields}>
            {filter.role === 'CUSTOMER' && (
              <div className={shared.field}>
                <label htmlFor="accounts-type">{t('admin.accounts.filter.type')}</label>
                <select
                  id="accounts-type"
                  value={filter.customerType ?? 'all'}
                  onChange={(event) =>
                    show({ customerType: oneOf(CUSTOMER_TYPES, event.target.value) })
                  }
                >
                  <option value="all">{t('admin.accounts.type.all')}</option>
                  {CUSTOMER_TYPES.map((type) => (
                    <option key={type} value={type}>
                      {t(`admin.accounts.type.${type}`)}
                    </option>
                  ))}
                </select>
              </div>
            )}
            <div className={shared.field}>
              <label htmlFor="accounts-sort">{t('admin.accounts.filter.sort')}</label>
              <select
                id="accounts-sort"
                value={filter.sort}
                onChange={(event) =>
                  show({ sort: oneOf(ACCOUNT_SORTS, event.target.value) ?? 'NEWEST' })
                }
              >
                {ACCOUNT_SORTS.map((sort) => (
                  <option key={sort} value={sort}>
                    {t(`admin.accounts.sort.${sort}`)}
                  </option>
                ))}
              </select>
            </div>
          </div>
        )}
      </section>

      {/* A refused change re-reads the list, and the account may no longer match the filter:
          the reason is then said here instead of on a row that is gone. */}
      {failure && !page?.items.some((account) => account.id === failure.id) && (
        <p className={shared.error} role="alert">
          {t(failure.message)}
        </p>
      )}
      {accounts.isError && !page && <ErrorState onRetry={() => void accounts.refetch()} />}
      {accounts.isPending && <Skeleton className={shared.loading} />}
      {page && (
        <>
          <p className={shared.count} aria-live="polite">
            {t('admin.accounts.count', { count: page.pagination.total })}
          </p>
          {page.items.length === 0 ? (
            <EmptyState title={t('admin.accounts.empty')} />
          ) : (
            <ul className={shared.list}>
              {page.items.map((account) => (
                <AccountRow
                  key={account.id}
                  account={account}
                  open={opened === account.id}
                  asking={asking?.id === account.id ? asking.change : null}
                  pending={change.isPending && change.variables.account.id === account.id}
                  error={failure?.id === account.id ? failure.message : null}
                  from={place}
                  onToggle={() => toggle(account.id)}
                  onAsk={(wanted) => {
                    setFailure(null)
                    setAsking({ id: account.id, change: wanted })
                  }}
                  onConfirm={() => asking && confirm(account, asking.change)}
                  onCancel={() => setAsking(null)}
                />
              ))}
            </ul>
          )}
          {page.pagination.totalPages > 1 && (
            <nav className={shared.pagination} aria-label={t('catalog.pagination')}>
              <button
                type="button"
                disabled={filter.page <= 1}
                onClick={() => show({ page: filter.page - 1 })}
              >
                {t('catalog.previous')}
              </button>
              <span>
                {filter.page} / {page.pagination.totalPages}
              </span>
              <button
                type="button"
                disabled={filter.page >= page.pagination.totalPages}
                onClick={() => show({ page: filter.page + 1 })}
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
