import { useState, type FormEvent } from 'react'
import { Link, useLocation, useParams } from 'react-router-dom'
import { OrderNumber } from '@/features/checkout/components/OrderNumber'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { orderDeskErrorMessage } from '../../errors'
import { BackLink } from '../../ui/BackLink'
import shared from '../../Workspace.module.css'
import { useWorkspace } from '../../workspace'
import {
  isClosed,
  isGathered,
  isPrintable,
  nextStatus,
  type OrderStatus,
  type StaffOrder,
  type StaffOrderEvent,
} from '../model'
import styles from '../Orders.module.css'
import { useMoveOrder, useStaffOrder } from '../queries'

/** One order: what was ordered, by whom, what happened to it, and its next step. */
export function StaffOrderPage() {
  const { t } = useI18n()
  const { id = '' } = useParams()
  const location = useLocation()
  // The list this order was opened from, as it was filtered; a link from elsewhere has none.
  const from = (location.state as { from?: unknown } | null)?.from
  const order = useStaffOrder(id)
  const status = order.error instanceof ApiError ? order.error.status : null

  return (
    <div className={shared.page}>
      <BackLink
        to={{ pathname: '/admin/orders', search: typeof from === 'string' ? from : '' }}
        label={t('admin.orders.title')}
      />
      <div className={shared.head}>
        <h1>{t('admin.orders.order')}</h1>
      </div>
      {status === 403 && (
        <p className={shared.error} role="alert">
          {t('admin.orders.error.FORBIDDEN')}
        </p>
      )}
      {(status === 404 || status === 400) && (
        <EmptyState title={t('admin.orders.error.NOT_FOUND')} />
      )}
      {order.isError && status !== 403 && status !== 404 && status !== 400 && !order.data && (
        <ErrorState onRetry={() => void order.refetch()} />
      )}
      {order.isPending && <Skeleton className={shared.loading} />}
      {order.data && status === null && <Details order={order.data} />}
    </div>
  )
}

const CONTACT_FIELDS = [
  ['contactName', 'checkout.field.contactName'],
  ['contactPhone', 'checkout.field.contactPhone'],
  ['carNumber', 'checkout.field.carNumber'],
  ['deliveryAddress', 'checkout.field.deliveryAddress'],
  ['deliveryDetails', 'checkout.field.deliveryDetails'],
  ['note', 'checkout.field.note'],
] as const satisfies ReadonlyArray<readonly [keyof StaffOrder['fulfillment'], MessageKey]>

function Details({ order }: { order: StaffOrder }) {
  const { t, lang } = useI18n()
  const { session } = useWorkspace()
  // Kept here, above the next step: a refusal must outlive the step it was given to, which is
  // replaced as soon as the order is read again and turns out to have changed.
  const move = useMoveOrder(session)
  return (
    <>
      <section className={shared.card}>
        <div className={shared.cardHead}>
          <span className={styles.status} data-status={order.status}>
            {t(`order.status.${order.status}`)}
          </span>
          {isPrintable(order) && (
            <Link to={`/admin/orders/${order.id}/print`} className={shared.secondary}>
              {t('admin.orders.print')}
            </Link>
          )}
        </div>
        <OrderNumber number={order.number} />
        <dl className={shared.facts}>
          <div>
            <dt>{t('order.placedAt')}</dt>
            <dd>{formatDateTime(order.createdAt)}</dd>
          </div>
          <div>
            <dt>{t('admin.orders.origin')}</dt>
            <dd>{t(`admin.orders.origin.${order.origin}`)}</dd>
          </div>
          {order.customer && (
            <div>
              <dt>{t('admin.orders.customer')}</dt>
              <dd>
                {order.customer.displayName}
                {order.customer.phone && ` · ${order.customer.phone}`}
              </dd>
            </div>
          )}
          <div>
            <dt>{t('checkout.method')}</dt>
            <dd>{t(`checkout.method.${order.deliveryMethod}`)}</dd>
          </div>
          {order.requestedAt && (
            <div>
              <dt>{t('admin.orders.requestedAt')}</dt>
              <dd>{formatDateTime(order.requestedAt)}</dd>
            </div>
          )}
          {CONTACT_FIELDS.map(
            ([field, label]) =>
              order.fulfillment[field] && (
                <div key={field}>
                  <dt>{t(label)}</dt>
                  <dd>{order.fulfillment[field]}</dd>
                </div>
              ),
          )}
        </dl>
      </section>

      <section className={shared.card} aria-labelledby="order-lines">
        <h2 id="order-lines">{t('admin.orders.lines')}</h2>
        <ul className={styles.lines}>
          {order.items.map((line) => (
            <li key={line.position}>
              <span className={styles.lineName}>
                {lang === 'ru' ? line.nameRu : line.nameUz} · {line.sku}
              </span>
              <strong>
                {formatUzs(line.lineTotalUzs)} {t('currency')}
              </strong>
              <span className={styles.lineMeta}>
                {line.quantity} × {t(`unit.${line.unit}`)} · {formatUzs(line.unitPriceUzs)}{' '}
                {t('currency')} ·{' '}
                {t('admin.orders.gathered', { done: line.fulfilledQuantity, all: line.quantity })}
                {line.fulfillmentSource &&
                  ` (${t(`admin.orders.source.${line.fulfillmentSource}`)})`}
              </span>
            </li>
          ))}
        </ul>
        <p className={styles.sum}>
          <span>{t('cart.total')}</span>
          <strong>
            {formatUzs(order.totalUzs)} {t('currency')}
          </strong>
        </p>
      </section>

      {/* Keyed by the version: once the order has changed, a half-made decision is dropped. */}
      {move.isError && (
        <p className={shared.error} role="alert">
          {t(orderDeskErrorMessage(move.error))}
        </p>
      )}
      {!isClosed(order) && <NextStep key={order.version} order={order} move={move} />}

      <section className={shared.card} aria-labelledby="order-history">
        <h2 id="order-history">{t('admin.orders.history')}</h2>
        <ol className={styles.events}>
          {order.events.map((event) => (
            <Event key={event.id} event={event} />
          ))}
        </ol>
      </section>
    </>
  )
}

function Event({ event }: { event: StaffOrderEvent }) {
  const { t } = useI18n()
  const what =
    event.action === 'ORDER_CREATED'
      ? t('admin.orders.event.ORDER_CREATED')
      : event.action === 'ORDER_STATUS_CHANGED' && event.fromStatus && event.toStatus
        ? t('admin.orders.event.ORDER_STATUS_CHANGED', {
            from: t(`order.status.${event.fromStatus}`),
            to: t(`order.status.${event.toStatus}`),
          })
        : t('admin.orders.event.other')
  return (
    <li>
      <strong>{what}</strong>
      <span>
        {formatDateTime(event.createdAt)}
        {event.actor && ` · ${event.actor.label}`}
      </span>
      {event.reason && <span>{event.reason}</span>}
    </li>
  )
}

/** What can be done with an open order: its next step, or cancelling it. Asked before it is done. */
function NextStep({ order, move }: { order: StaffOrder; move: ReturnType<typeof useMoveOrder> }) {
  const { t } = useI18n()
  const { session } = useWorkspace()
  const [asking, setAsking] = useState<OrderStatus | null>(null)
  const next = nextStatus(order)
  const waitsForGathering = next === 'READY' && !isGathered(order)

  if (session.user.role !== 'ADMIN') {
    return <p className={shared.hint}>{t('admin.orders.adminOnly')}</p>
  }
  if (order.inventoryWorkflow !== 'LEGACY') {
    return <p className={shared.hint}>{t('admin.orders.stockWorkflow')}</p>
  }

  const ask = (status: OrderStatus) => {
    move.reset()
    setAsking(status)
  }
  const confirm = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!asking) return
    const reason = new FormData(event.currentTarget).get('reason')
    move.mutate(
      { order, status: asking, reason: typeof reason === 'string' ? reason.trim() : null },
      { onSettled: () => setAsking(null) },
    )
  }

  return (
    <section className={shared.card} aria-labelledby="order-next">
      <h2 id="order-next">{t('admin.orders.next')}</h2>
      {asking ? (
        <form className={shared.confirm} onSubmit={confirm}>
          <p>
            {asking === 'CANCELLED'
              ? t('admin.orders.confirm.cancel')
              : t('admin.orders.confirm.question', {
                  from: t(`order.status.${order.status}`),
                  to: t(`order.status.${asking}`),
                })}
          </p>
          {asking === 'CANCELLED' && (
            <div className={styles.reasonField}>
              <label htmlFor="cancel-reason">{t('admin.orders.cancel.reason')}</label>
              <textarea
                id="cancel-reason"
                name="reason"
                required
                maxLength={2000}
                // Spaces alone are no reason: the browser says so instead of the API refusing.
                onChange={(event) =>
                  event.target.setCustomValidity(
                    event.target.value.trim() ? '' : t('admin.orders.cancel.reasonBlank'),
                  )
                }
              />
            </div>
          )}
          <div className={shared.actions}>
            <button type="submit" className={shared.primary} disabled={move.isPending}>
              {t('admin.orders.confirm.yes')}
            </button>
            <button
              type="button"
              className={shared.secondary}
              disabled={move.isPending}
              onClick={() => setAsking(null)}
            >
              {t('admin.orders.confirm.no')}
            </button>
          </div>
        </form>
      ) : (
        <>
          {waitsForGathering && <p className={shared.hint}>{t('admin.orders.notGathered')}</p>}
          <div className={shared.rows}>
            {next && (
              <button
                type="button"
                className={shared.rowAction}
                disabled={waitsForGathering}
                onClick={() => ask(next)}
              >
                {t(`admin.orders.move.${next}`)}
              </button>
            )}
            <button
              type="button"
              className={shared.rowAction}
              data-danger="true"
              onClick={() => ask('CANCELLED')}
            >
              {t('admin.orders.cancel')}
            </button>
          </div>
        </>
      )}
    </section>
  )
}
