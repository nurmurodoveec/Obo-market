import { Link, useParams, useSearchParams } from 'react-router-dom'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { financeErrorMessage } from '../../errors'
import { BackLink } from '../../ui/BackLink'
import shared from '../../Workspace.module.css'
import { AccountActions } from '../components/AccountActions'
import { PaymentRow } from '../components/OrderPayment'
import styles from '../Finance.module.css'
import { pageOf, type LedgerEntry } from '../model'
import { useCustomerAccount, useCustomerPayments } from '../queries'
import { Pages } from './Pages'

/**
 * One customer's account: what they owe, every movement that made it so with the balance after
 * it, and the payments received from them. Each list has its own page in the address bar.
 */
export function CustomerAccountPage() {
  const { t } = useI18n()
  const { customerId = '' } = useParams()
  const [params, setParams] = useSearchParams()
  const page = pageOf(params.get('page'))
  const paymentsPage = pageOf(params.get('payments'))
  const account = useCustomerAccount(customerId, page)
  const payments = useCustomerPayments(customerId, paymentsPage)
  const status = account.error instanceof ApiError ? account.error.status : null
  const missing = status === 404 || status === 400

  const show = (name: 'page' | 'payments', at: number) => {
    const next = new URLSearchParams(params)
    if (at > 1) next.set(name, String(at))
    else next.delete(name)
    setParams(next)
  }

  const data = account.data
  return (
    <div className={shared.page}>
      <BackLink to="/admin/finance" label={t('admin.finance.title')} />
      <div className={shared.head}>
        <h1>{data && !missing ? data.customer.displayName : t('admin.finance.account.title')}</h1>
      </div>
      {missing && <EmptyState title={t('admin.finance.error.NOT_FOUND')} />}
      {account.isError && status !== null && !missing && !data && (
        <p className={shared.error} role="alert">
          {t(financeErrorMessage(account.error))}
        </p>
      )}
      {account.isError && status === null && !data && (
        <ErrorState onRetry={() => void account.refetch()} />
      )}
      {account.isPending && <Skeleton className={shared.loading} />}
      {data && !missing && (
        <>
          <section className={shared.card} aria-labelledby="account-balance">
            <h2 id="account-balance">{t('admin.finance.account.balance')}</h2>
            <dl className={styles.figures}>
              <div data-owed={data.balanceUzs !== '0'}>
                <dt>{t('admin.finance.account.owes')}</dt>
                <dd>
                  {formatUzs(data.balanceUzs)} {t('currency')}
                </dd>
              </div>
              {data.customer.phone && (
                <div>
                  <dt>{t('auth.phone')}</dt>
                  <dd>{data.customer.phone}</dd>
                </div>
              )}
            </dl>
          </section>

          <AccountActions account={data} />

          <section className={shared.card} aria-labelledby="account-entries">
            <h2 id="account-entries">{t('admin.finance.account.entries')}</h2>
            {data.entries.length === 0 ? (
              <p className={shared.hint}>{t('admin.finance.account.noEntries')}</p>
            ) : (
              <ul className={styles.records}>
                {data.entries.map((entry) => (
                  <Entry key={entry.id} entry={entry} />
                ))}
              </ul>
            )}
            <Pages
              page={page}
              totalPages={data.pagination.totalPages}
              label={t('admin.finance.account.entriesPages')}
              onShow={(at) => show('page', at)}
            />
          </section>

          <section className={shared.card} aria-labelledby="account-payments">
            <h2 id="account-payments">{t('admin.finance.payments')}</h2>
            {payments.isPending && <Skeleton className={shared.loading} />}
            {payments.isError && !payments.data && (
              <>
                <p className={shared.problem}>{t(financeErrorMessage(payments.error))}</p>
                <div className={shared.actions}>
                  <button
                    type="button"
                    className={shared.secondary}
                    onClick={() => void payments.refetch()}
                  >
                    {t('state.retry')}
                  </button>
                </div>
              </>
            )}
            {payments.data &&
              (payments.data.items.length === 0 ? (
                <p className={shared.hint}>{t('admin.finance.account.noPayments')}</p>
              ) : (
                <ul className={styles.records}>
                  {payments.data.items.map((payment) => (
                    <PaymentRow
                      key={payment.id}
                      payment={payment}
                      withOrder
                      correcting={{
                        expectedVersion: data.customer.version,
                        guest: false,
                        balanceUzs: data.balanceUzs,
                        // What the order costs is not shown here; the API checks it.
                        order: null,
                      }}
                    />
                  ))}
                </ul>
              ))}
            {payments.data && (
              <Pages
                page={paymentsPage}
                totalPages={payments.data.pagination.totalPages}
                label={t('admin.finance.account.paymentsPages')}
                onShow={(at) => show('payments', at)}
              />
            )}
          </section>
        </>
      )}
    </div>
  )
}

/** One movement: what it was, by how much the debt changed, and what was owed after it. */
function Entry({ entry }: { entry: LedgerEntry }) {
  const { t } = useI18n()
  const less = entry.amountUzs.startsWith('-')
  return (
    <li>
      <span className={styles.what}>{t(`admin.finance.kind.${entry.kind}`)}</span>
      <strong>
        {less ? '−' : '+'}
        {formatUzs(less ? entry.amountUzs.slice(1) : entry.amountUzs)} {t('currency')}
      </strong>
      <span className={styles.meta}>
        <span>{formatDateTime(entry.createdAt)}</span>
        <span>{entry.actor.label}</span>
        <span>
          {t('admin.finance.account.after', {
            amount: `${formatUzs(entry.balanceAfterUzs)} ${t('currency')}`,
          })}
        </span>
        {entry.order && (
          <Link to={`/admin/orders/${entry.order.id}`}>{t('admin.finance.toOrder')}</Link>
        )}
        {entry.reason && <span>{entry.reason}</span>}
      </span>
    </li>
  )
}
