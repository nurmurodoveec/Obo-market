import type { FormEvent } from 'react'
import { Link, useLocation, useSearchParams } from 'react-router-dom'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { BackLink } from '../../ui/BackLink'
import shared from '../../Workspace.module.css'
import { useWorkspace } from '../../workspace'
import {
  LISTED_STATUSES,
  normalizeFilter,
  ORDER_SORTS,
  type OrderFilter,
  type OrderStatus,
  type StaffOrderSummary,
} from '../model'
import styles from '../Orders.module.css'
import { useOverview, useStaffOrders } from '../queries'

const oneOf = <T extends string>(values: readonly T[], value: string | null): T | null =>
  values.find((candidate) => candidate === value) ?? null

/** The filter lives in the address bar, so a list can be reloaded, bookmarked and sent on. */
function readFilter(params: URLSearchParams): OrderFilter {
  return normalizeFilter({
    status: oneOf(LISTED_STATUSES, params.get('status')),
    sort: oneOf(ORDER_SORTS, params.get('sort')) ?? 'created_desc',
    query: params.get('q') ?? '',
    page: Number(params.get('page')),
  })
}

function writeFilter(filter: OrderFilter): URLSearchParams {
  const { status, sort, query, page } = normalizeFilter(filter)
  const params = new URLSearchParams()
  if (status) params.set('status', status)
  if (sort !== 'created_desc') params.set('sort', sort)
  if (query) params.set('q', query)
  if (page > 1) params.set('page', String(page))
  return params
}

/** The steps an order waits at for someone to act, with the count the overview has for each. */
const WAITING = [
  ['NEW', 'newOrders'],
  ['CONFIRMED', 'confirmedOrders'],
  ['PREPARING', 'preparingOrders'],
  ['READY', 'readyOrders'],
] as const satisfies ReadonlyArray<readonly [OrderStatus, string]>

/**
 * The orders the shop has to handle. The administrator sees all of them and what is still owed;
 * an employee the ones their roles allow.
 */
export function StaffOrdersPage() {
  const { t } = useI18n()
  const { session } = useWorkspace()
  const [params, setParams] = useSearchParams()
  const { search: place } = useLocation()
  const filter = readFilter(params)
  const orders = useStaffOrders(filter)
  const overview = useOverview(session.user.role === 'ADMIN')

  const show = (patch: Partial<OrderFilter>) =>
    setParams(writeFilter({ ...filter, page: 1, ...patch }))
  const search = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const query = new FormData(event.currentTarget).get('q')
    show({ query: typeof query === 'string' ? query : '' })
  }

  const page = orders.data
  const refused = orders.error instanceof ApiError && orders.error.status === 403
  return (
    <div className={shared.page}>
      <BackLink to="/admin" label={t('admin.title')} toTheSections />
      <div className={shared.head}>
        <h1>{t('admin.orders.title')}</h1>
      </div>

      {overview.data && (
        <section className={styles.steps} aria-label={t('admin.orders.overview')}>
          {WAITING.map(([status, count]) => (
            <button
              key={status}
              type="button"
              className={styles.step}
              aria-pressed={filter.status === status}
              onClick={() => show({ status: filter.status === status ? null : status })}
            >
              <strong>{overview.data[count]}</strong>
              {t(`order.status.${status}`)}
            </button>
          ))}
        </section>
      )}

      <section className={shared.filters} aria-label={t('admin.orders.filters')}>
        {/* Keyed by the query so the field follows the address bar, back button included. */}
        <form key={filter.query} className={shared.search} role="search" onSubmit={search}>
          <label className="visually-hidden" htmlFor="orders-search">
            {t('admin.orders.search')}
          </label>
          <input
            id="orders-search"
            name="q"
            type="search"
            maxLength={160}
            defaultValue={filter.query}
            placeholder={t('admin.orders.search')}
          />
          <button type="submit">{t('search.submit')}</button>
        </form>
        <div className={shared.fields}>
          <div className={shared.field}>
            <label htmlFor="orders-status">{t('admin.orders.filter.status')}</label>
            <select
              id="orders-status"
              value={filter.status ?? 'all'}
              onChange={(event) => show({ status: oneOf(LISTED_STATUSES, event.target.value) })}
            >
              <option value="all">{t('admin.orders.status.all')}</option>
              {LISTED_STATUSES.map((status) => (
                <option key={status} value={status}>
                  {t(`order.status.${status}`)}
                </option>
              ))}
            </select>
          </div>
          <div className={shared.field}>
            <label htmlFor="orders-sort">{t('admin.orders.filter.sort')}</label>
            <select
              id="orders-sort"
              value={filter.sort}
              onChange={(event) =>
                show({ sort: oneOf(ORDER_SORTS, event.target.value) ?? 'created_desc' })
              }
            >
              {ORDER_SORTS.map((sort) => (
                <option key={sort} value={sort}>
                  {t(`admin.orders.sort.${sort}`)}
                </option>
              ))}
            </select>
          </div>
        </div>
      </section>

      {refused && (
        <p className={shared.error} role="alert">
          {t('admin.orders.error.FORBIDDEN')}
        </p>
      )}
      {orders.isError && !refused && !page && <ErrorState onRetry={() => void orders.refetch()} />}
      {orders.isPending && <Skeleton className={shared.loading} />}
      {page && !refused && (
        <>
          <p className={shared.count} aria-live="polite">
            {t('admin.orders.count', { count: page.pagination.total })}
          </p>
          {page.items.length === 0 ? (
            <EmptyState title={t('admin.orders.empty')} />
          ) : (
            <ul className={shared.list}>
              {page.items.map((order) => (
                <Row key={order.id} order={order} from={place} />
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

/** @param from the list's own filter, for the order's page to lead back to */
function Row({ order, from }: { order: StaffOrderSummary; from: string }) {
  const { t } = useI18n()
  const owed = order.remainingUzs !== undefined && order.remainingUzs !== '0'
  return (
    <li>
      <Link to={`/admin/orders/${order.id}`} state={{ from }} className={styles.row}>
        <span className={styles.who}>{order.customer?.displayName ?? order.contactName}</span>
        <strong className={styles.total}>
          {formatUzs(order.totalUzs)} {t('currency')}
        </strong>
        <span className={styles.meta}>
          <span className={styles.status} data-status={order.status}>
            {t(`order.status.${order.status}`)}
          </span>
          <span>{formatDateTime(order.createdAt)}</span>
          <span>{t(`checkout.method.${order.deliveryMethod}`)}</span>
          {/* The last eight digits are enough to tell two orders apart by eye. */}
          <span aria-label={order.number}>…{order.number.slice(-8)}</span>
        </span>
        {owed && (
          <span className={styles.owed}>
            {t('admin.orders.remaining', {
              amount: `${formatUzs(order.remainingUzs ?? '0')} ${t('currency')}`,
            })}
          </span>
        )}
      </Link>
    </li>
  )
}
