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
import { OrderPayment } from '../../finance/components/OrderPayment'
import { BackLink } from '../../ui/BackLink'
import shared from '../../Workspace.module.css'
import { useWorkspace } from '../../workspace'
import {
  correctionOf,
  draftOf,
  gatherAll,
  isClosed,
  isCorrectable,
  isGathered,
  isPrintable,
  nextStatus,
  SOURCES,
  type FulfillmentSource,
  type LineDraft,
  type OrderStatus,
  type StaffOrder,
  type StaffOrderEvent,
} from '../model'
import styles from '../Orders.module.css'
import { useCorrectOrder, useMoveOrder, useStaffOrder } from '../queries'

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
  const { t } = useI18n()
  const { session } = useWorkspace()
  // Kept here, above the next step: a refusal must outlive the step it was given to, which is
  // replaced as soon as the order is read again and turns out to have changed.
  const move = useMoveOrder(session)
  const correct = useCorrectOrder(session)
  const [correcting, setCorrecting] = useState(false)
  const mayCorrect = session.user.role === 'ADMIN' && isCorrectable(order)
  // One refusal at a time: beginning anything forgets what the last attempt was told.
  const forget = () => {
    move.reset()
    correct.reset()
  }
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
        <div className={shared.cardHead}>
          <h2 id="order-lines">{t('admin.orders.lines')}</h2>
          {mayCorrect && !correcting && (
            <button
              type="button"
              className={shared.secondary}
              onClick={() => {
                forget()
                setCorrecting(true)
              }}
            >
              {t('admin.orders.correct')}
            </button>
          )}
        </div>
        {correct.isError && (
          <p className={shared.error} role="alert">
            {t(orderDeskErrorMessage(correct.error))}
          </p>
        )}
        {mayCorrect && correcting ? (
          // Keyed by the version: once the order has changed, what was typed for the old one goes.
          <CorrectionForm
            key={order.version}
            order={order}
            correct={correct}
            onClose={() => setCorrecting(false)}
          />
        ) : (
          <Lines order={order} />
        )}
      </section>

      {!correcting && <OrderPayment orderId={order.id} />}

      {/* Keyed by the version: once the order has changed, a half-made decision is dropped. */}
      {move.isError && (
        <p className={shared.error} role="alert">
          {t(orderDeskErrorMessage(move.error))}
        </p>
      )}
      {!isClosed(order) && !correcting && (
        <NextStep key={order.version} order={order} move={move} forget={forget} />
      )}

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

function Lines({ order }: { order: StaffOrder }) {
  const { t, lang } = useI18n()
  return (
    <>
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
              {line.fulfillmentSource && ` (${t(`admin.orders.source.${line.fulfillmentSource}`)})`}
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
    </>
  )
}

const PROBLEM_TEXT = {
  quantity: 'admin.orders.correct.problem.quantity',
  gathered: 'admin.orders.correct.problem.gathered',
  source: 'admin.orders.correct.problem.source',
  ungathered: 'admin.orders.correct.problem.ungathered',
} as const satisfies Record<string, MessageKey>

/**
 * The order's lines, open for correcting: how many of each are ordered, how many are gathered and
 * where from. A line with none left is taken out. What a line costs and is sold as stays.
 */
function CorrectionForm({
  order,
  correct,
  onClose,
}: {
  order: StaffOrder
  correct: ReturnType<typeof useCorrectOrder>
  onClose: () => void
}) {
  const { t, lang } = useI18n()
  const [drafts, setDrafts] = useState(() => draftOf(order))
  const result = correctionOf(order, drafts)
  const blocked = result.problems.size > 0 || !result.changed || result.empty
  const type = (position: number, patch: Partial<LineDraft>) =>
    setDrafts((typed) =>
      typed.map((draft) => (draft.position === position ? { ...draft, ...patch } : draft)),
    )
  const save = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const reason = new FormData(event.currentTarget).get('reason')
    // The browser asks for the reason before it lets the form go; this is for one that did not.
    if (blocked || typeof reason !== 'string' || !reason.trim()) return
    correct.mutate({ order, reason: reason.trim(), lines: result.lines }, { onSuccess: onClose })
  }

  return (
    <form className={styles.correction} onSubmit={save}>
      <div
        className={styles.gatherAll}
        role="group"
        aria-label={t('admin.orders.correct.gatherAll')}
      >
        <span aria-hidden="true">{t('admin.orders.correct.gatherAll')}</span>
        {SOURCES.map((source) => (
          <button
            key={source}
            type="button"
            className={shared.secondary}
            onClick={() => setDrafts((typed) => gatherAll(typed, source))}
          >
            {t(`admin.orders.source.${source}`)}
          </button>
        ))}
      </div>
      {order.items.map((line) => {
        const draft = drafts.find((typed) => typed.position === line.position)
        if (!draft) return null
        const problem = result.problems.get(line.position)
        const removed = draft.quantity.trim() === '0'
        const nothingGathered = removed || !Number(draft.gathered)
        const id = `line-${line.position}`
        return (
          <fieldset key={line.position} className={styles.correctedLine}>
            <legend>
              {lang === 'ru' ? line.nameRu : line.nameUz} · {line.sku}
            </legend>
            <span className={styles.lineMeta}>
              {t(`unit.${line.unit}`)} · {formatUzs(line.unitPriceUzs)} {t('currency')}
            </span>
            <div className={styles.controls}>
              <div className={styles.control}>
                <label htmlFor={`${id}-quantity`}>{t('admin.orders.correct.quantity')}</label>
                <input
                  id={`${id}-quantity`}
                  inputMode="numeric"
                  autoComplete="off"
                  value={draft.quantity}
                  aria-invalid={problem === 'quantity'}
                  aria-describedby={problem || removed ? `${id}-note` : undefined}
                  onChange={(event) => type(line.position, { quantity: event.target.value })}
                />
              </div>
              <div className={styles.control}>
                <label htmlFor={`${id}-gathered`}>{t('admin.orders.correct.gathered')}</label>
                <input
                  id={`${id}-gathered`}
                  inputMode="numeric"
                  autoComplete="off"
                  value={removed ? '0' : draft.gathered}
                  disabled={removed}
                  aria-invalid={problem === 'gathered' || problem === 'ungathered'}
                  aria-describedby={problem ? `${id}-note` : undefined}
                  onChange={(event) => type(line.position, { gathered: event.target.value })}
                />
              </div>
              <div className={styles.control}>
                <label htmlFor={`${id}-source`}>{t('admin.orders.correct.source')}</label>
                <select
                  id={`${id}-source`}
                  value={nothingGathered ? '' : draft.source}
                  disabled={nothingGathered}
                  aria-invalid={problem === 'source'}
                  aria-describedby={problem ? `${id}-note` : undefined}
                  onChange={(event) =>
                    type(line.position, { source: event.target.value as FulfillmentSource | '' })
                  }
                >
                  <option value="">{t('admin.orders.correct.source.none')}</option>
                  {SOURCES.map((source) => (
                    <option key={source} value={source}>
                      {t(`admin.orders.source.${source}`)}
                    </option>
                  ))}
                </select>
              </div>
            </div>
            {problem ? (
              <p id={`${id}-note`} className={shared.problem}>
                {t(PROBLEM_TEXT[problem])}
              </p>
            ) : (
              removed && (
                <p id={`${id}-note`} className={styles.lineMeta}>
                  {t('admin.orders.correct.removed')}
                </p>
              )
            )}
          </fieldset>
        )
      })}
      <p className={styles.sum}>
        <span>{t('cart.total')}</span>
        <strong>
          {result.totalUzs !== order.totalUzs && `${formatUzs(order.totalUzs)} → `}
          {formatUzs(result.totalUzs)} {t('currency')}
        </strong>
      </p>
      <div className={styles.reasonField}>
        <label htmlFor="correction-reason">{t('admin.orders.correct.reason')}</label>
        <textarea
          id="correction-reason"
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
      {result.empty && <p className={shared.problem}>{t('admin.orders.correct.empty')}</p>}
      {!result.changed && <p className={shared.hint}>{t('admin.orders.correct.unchanged')}</p>}
      <div className={shared.actions}>
        <button type="submit" className={shared.primary} disabled={blocked || correct.isPending}>
          {t('admin.orders.correct.save')}
        </button>
        <button
          type="button"
          className={shared.secondary}
          disabled={correct.isPending}
          onClick={onClose}
        >
          {t('admin.orders.correct.discard')}
        </button>
      </div>
    </form>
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
        : event.action === 'ORDER_CORRECTED'
          ? t('admin.orders.event.ORDER_CORRECTED')
          : t('admin.orders.event.other')
  // A correction records what the order came to before it and after.
  const before = amount(event.details?.beforeTotalUzs)
  const after = amount(event.details?.totalUzs)
  return (
    <li>
      <strong>{what}</strong>
      <span>
        {formatDateTime(event.createdAt)}
        {event.actor && ` · ${event.actor.label}`}
      </span>
      {event.action === 'ORDER_CORRECTED' && before && after && (
        <span>
          {t('cart.total')}: {formatUzs(before)} → {formatUzs(after)} {t('currency')}
        </span>
      )}
      {event.reason && <span>{event.reason}</span>}
    </li>
  )
}

const amount = (value: unknown) =>
  typeof value === 'string' && /^[1-9][0-9]{0,18}$/.test(value) ? value : null

/** What can be done with an open order: its next step, or cancelling it. Asked before it is done. */
function NextStep({
  order,
  move,
  forget,
}: {
  order: StaffOrder
  move: ReturnType<typeof useMoveOrder>
  forget: () => void
}) {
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
    forget()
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
