import type { FormEvent } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatUzs } from '@/shared/lib/money'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { financeErrorMessage } from '../../errors'
import { BackLink } from '../../ui/BackLink'
import shared from '../../Workspace.module.css'
import styles from '../Finance.module.css'
import { MAX_SEARCH, pageOf, type CustomerBalance } from '../model'
import { useCustomerBalances } from '../queries'
import { Pages } from './Pages'

/** Customers by name with what each owes. The search and the page live in the address bar. */
export function FinanceCustomersPage() {
  const { t } = useI18n()
  const [params, setParams] = useSearchParams()
  const query = (params.get('q') ?? '').trim().slice(0, MAX_SEARCH)
  const page = pageOf(params.get('page'))
  const customers = useCustomerBalances(query, page)

  const show = (search: string, at: number) => {
    const next = new URLSearchParams()
    if (search) next.set('q', search)
    if (at > 1) next.set('page', String(at))
    setParams(next)
  }
  const search = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const typed = new FormData(event.currentTarget).get('q')
    show(typeof typed === 'string' ? typed.trim() : '', 1)
  }

  const found = customers.data
  const refused = customers.error instanceof ApiError && customers.error.status !== 0
  return (
    <div className={shared.page}>
      <BackLink to="/admin" label={t('admin.title')} toTheSections />
      <div className={shared.head}>
        <h1>{t('admin.finance.title')}</h1>
      </div>
      <p className={shared.lead}>{t('admin.finance.lead')}</p>
      <section className={shared.filters} aria-label={t('admin.finance.search')}>
        {/* Keyed by the query so the field follows the address bar, back button included. */}
        <form key={query} className={shared.search} role="search" onSubmit={search}>
          <label className="visually-hidden" htmlFor="finance-search">
            {t('admin.finance.search')}
          </label>
          <input
            id="finance-search"
            name="q"
            type="search"
            maxLength={MAX_SEARCH}
            defaultValue={query}
            placeholder={t('admin.finance.search')}
          />
          <button type="submit">{t('search.submit')}</button>
        </form>
      </section>

      {customers.isError && refused && !found && (
        <p className={shared.error} role="alert">
          {t(financeErrorMessage(customers.error))}
        </p>
      )}
      {customers.isError && !refused && !found && (
        <ErrorState onRetry={() => void customers.refetch()} />
      )}
      {customers.isPending && <Skeleton className={shared.loading} />}
      {found && (
        <>
          <p className={shared.count} aria-live="polite">
            {t('admin.finance.count', { count: found.pagination.total })}
          </p>
          {found.items.length === 0 ? (
            <EmptyState title={t('admin.finance.empty')} />
          ) : (
            <ul className={shared.list}>
              {found.items.map((customer) => (
                <Row key={customer.id} customer={customer} />
              ))}
            </ul>
          )}
          <Pages
            page={page}
            totalPages={found.pagination.totalPages}
            onShow={(at) => show(query, at)}
          />
        </>
      )}
    </div>
  )
}

function Row({ customer }: { customer: CustomerBalance }) {
  const { t } = useI18n()
  const owes = customer.balanceUzs !== '0'
  return (
    <li>
      <Link to={`/admin/finance/${customer.id}`} className={styles.row}>
        <span className={styles.what}>{customer.displayName}</span>
        <span className={styles.balance} data-owed={owes}>
          {owes ? `${formatUzs(customer.balanceUzs)} ${t('currency')}` : t('admin.finance.noDebt')}
        </span>
        {customer.phone && <span className={styles.meta}>{customer.phone}</span>}
      </Link>
    </li>
  )
}
