import { useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import { Skeleton } from '@/shared/ui/states'
import { financeErrorMessage } from '../../errors'
import shared from '../../Workspace.module.css'
import { useWorkspace } from '../../workspace'
import styles from '../Finance.module.css'
import {
  isOutcomeUnknown,
  isSettleable,
  PAYMENT_METHODS,
  SETTLEMENT_MODES,
  settlementOf,
  shopClock,
  type OrderFinance,
  type Payment,
  type PaymentMethod,
  type Settlement,
  type SettlementDraft,
  type SettlementMode,
} from '../model'
import { UnknownOutcomeError, useOrderFinance, useSettleOrder } from '../queries'

const PROBLEM_TEXT = {
  amount: 'admin.finance.settle.problem.amount',
  time: 'admin.finance.settle.problem.time',
  future: 'admin.finance.settle.problem.future',
} as const satisfies Record<string, MessageKey>

/**
 * What was paid for an order and what is still owed, and, once the order is completed, the form
 * that records it as paid for. Only the administrator is shown it: the API answers nobody else.
 */
export function OrderPayment({ orderId }: { orderId: string }) {
  const { t } = useI18n()
  const { session } = useWorkspace()
  const finance = useOrderFinance(orderId, session.user.role === 'ADMIN')
  // Kept here, above the form: a refusal must outlive the form it was given to, which is replaced
  // as soon as the order is read again and turns out to have changed.
  const settle = useSettleOrder(session)
  if (session.user.role !== 'ADMIN') return null
  const money = finance.data
  return (
    <section className={shared.card} aria-labelledby="order-payment">
      <h2 id="order-payment">{t('admin.finance.order.title')}</h2>
      {finance.isPending && <Skeleton className={shared.loading} />}
      {finance.isError && !money && (
        <>
          <p className={shared.problem}>{t(financeErrorMessage(finance.error))}</p>
          <div className={shared.actions}>
            <button
              type="button"
              className={shared.secondary}
              onClick={() => void finance.refetch()}
            >
              {t('state.retry')}
            </button>
          </div>
        </>
      )}
      {money && (
        <>
          <dl className={styles.figures}>
            <div>
              <dt>{t('cart.total')}</dt>
              <dd>
                {formatUzs(money.totalUzs)} {t('currency')}
              </dd>
            </div>
            <div>
              <dt>{t('admin.finance.paid')}</dt>
              <dd>
                {formatUzs(money.paidUzs)} {t('currency')}
              </dd>
            </div>
            <div data-owed={money.remainingUzs !== '0'}>
              <dt>{t('admin.finance.remaining')}</dt>
              <dd>
                {formatUzs(money.remainingUzs)} {t('currency')}
              </dd>
            </div>
          </dl>
          {money.settlement ? (
            <p className={shared.hint}>
              {t(`admin.finance.settled.${money.settlement.mode}`)} ·{' '}
              {formatDateTime(money.settlement.settledAt)} · {money.settlement.actor.label}
            </p>
          ) : (
            <p className={shared.hint}>
              {t(
                money.status === 'COMPLETED'
                  ? money.payments.length > 0
                    ? 'admin.finance.legacyReview'
                    : 'admin.finance.unsettled'
                  : money.status === 'CANCELLED'
                    ? 'admin.finance.cancelled'
                    : 'admin.finance.notYet',
              )}
            </p>
          )}
          {money.payments.length > 0 && (
            <ul className={styles.records} aria-label={t('admin.finance.payments')}>
              {money.payments.map((payment) => (
                <PaymentRow key={payment.id} payment={payment} />
              ))}
            </ul>
          )}
          {money.customerId && (
            <Link to={`/admin/finance/${money.customerId}`} className={shared.secondary}>
              {t('admin.finance.account.open')}
            </Link>
          )}
          {settle.isError && (
            <p className={shared.error} role="alert">
              {t(
                settle.error instanceof UnknownOutcomeError
                  ? 'admin.finance.error.unknownOutcome'
                  : financeErrorMessage(settle.error),
              )}
            </p>
          )}
          {isSettleable(money) && (
            // Keyed by the version: once the order has changed, a half-made decision is dropped.
            <SettlementForm key={money.version} finance={money} settle={settle} />
          )}
        </>
      )}
    </section>
  )
}

/** One payment: what it counts as now, how and when it came, and who recorded it. */
export function PaymentRow({
  payment,
  withOrder = false,
}: {
  payment: Payment
  withOrder?: boolean
}) {
  const { t } = useI18n()
  const corrected = payment.correctionRevision > 0
  return (
    <li>
      <span className={styles.what}>{t(`admin.finance.method.${payment.method}`)}</span>
      <strong>
        {formatUzs(payment.effectiveAmountUzs)} {t('currency')}
      </strong>
      <span className={styles.meta}>
        <span>{formatDateTime(payment.receivedAt ?? payment.recordedAt)}</span>
        <span>{payment.actor.label}</span>
        {corrected && (
          <span>
            {t('admin.finance.corrected', {
              amount: `${formatUzs(payment.amountUzs)} ${t('currency')}`,
            })}
          </span>
        )}
        {withOrder && payment.orderId && (
          <Link to={`/admin/orders/${payment.orderId}`}>{t('admin.finance.toOrder')}</Link>
        )}
      </span>
    </li>
  )
}

/**
 * Records a completed order as paid for: in full, in part with the rest owed, or all of it owed.
 * Asked before it is done, with what will be kept spelled out.
 */
function SettlementForm({
  finance,
  settle,
}: {
  finance: OrderFinance
  settle: ReturnType<typeof useSettleOrder>
}) {
  const { t } = useI18n()
  const guest = finance.customerId === null
  const [draft, setDraft] = useState<SettlementDraft>(() => ({
    mode: 'FULL',
    paid: '',
    method: 'CASH',
    receivedAt: shopClock(new Date()),
  }))
  // What is being confirmed, under the id it is sent with: the same id for every try of it.
  const [asking, setAsking] = useState<{
    settlement: Settlement
    owedUzs: string
    id: string
  } | null>(null)
  const [problem, setProblem] = useState<MessageKey | null>(null)
  const type = (patch: Partial<SettlementDraft>) => {
    setProblem(null)
    setDraft((typed) => ({ ...typed, ...patch }))
  }
  const review = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    settle.reset()
    const checked = settlementOf(finance, draft, new Date(), guest)
    if (checked.problem) {
      setProblem(PROBLEM_TEXT[checked.problem])
      return
    }
    setAsking({ ...checked, id: crypto.randomUUID() })
  }
  const confirm = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    // One at a time: a second request for the same operation would only be told to wait.
    if (!asking || settle.isPending) return
    settle.mutate(
      { finance, settlement: asking.settlement, operationId: asking.id },
      {
        // A refusal ends the try, and the form opens again on what was typed. Anything else
        // keeps what was being confirmed, so the very same operation can be sent again.
        onError: (error) => {
          if (error instanceof ApiError && !isOutcomeUnknown(error)) setAsking(null)
        },
      },
    )
  }
  const lostAnswer = settle.error instanceof UnknownOutcomeError

  if (asking) {
    const { settlement, owedUzs } = asking
    return (
      <form className={shared.confirm} onSubmit={confirm}>
        <p>{t('admin.finance.settle.question')}</p>
        <dl className={styles.review}>
          <div>
            <dt>{t('admin.finance.settle.mode')}</dt>
            <dd>{t(`admin.finance.mode.${settlement.mode}`)}</dd>
          </div>
          <div>
            <dt>{t('admin.finance.settle.received')}</dt>
            <dd>
              {formatUzs(settlement.paidUzs)} {t('currency')}
            </dd>
          </div>
          <div>
            <dt>{t('admin.finance.settle.owed')}</dt>
            <dd>
              {formatUzs(owedUzs)} {t('currency')}
            </dd>
          </div>
          {settlement.method && settlement.receivedAt && (
            <>
              <div>
                <dt>{t('admin.finance.settle.method')}</dt>
                <dd>{t(`admin.finance.method.${settlement.method}`)}</dd>
              </div>
              <div>
                <dt>{t('admin.finance.settle.time')}</dt>
                <dd>{formatDateTime(settlement.receivedAt)}</dd>
              </div>
            </>
          )}
        </dl>
        <div className={shared.actions}>
          <button type="submit" className={shared.primary} disabled={settle.isPending}>
            {t(lostAnswer ? 'admin.finance.settle.again' : 'admin.finance.settle.confirm')}
          </button>
          <button
            type="button"
            className={shared.secondary}
            disabled={settle.isPending}
            onClick={() => {
              settle.reset()
              setAsking(null)
            }}
          >
            {t('admin.finance.settle.back')}
          </button>
        </div>
      </form>
    )
  }

  const mode = guest ? 'FULL' : draft.mode
  return (
    <form className={styles.settlement} onSubmit={review} noValidate>
      <h3>{t('admin.finance.settle.title')}</h3>
      {guest && <p className={shared.hint}>{t('admin.finance.settle.guest')}</p>}
      <div className={shared.fields}>
        <div className={shared.field}>
          <label htmlFor="settle-mode">{t('admin.finance.settle.mode')}</label>
          <select
            id="settle-mode"
            value={mode}
            disabled={guest}
            onChange={(event) => type({ mode: event.target.value as SettlementMode })}
          >
            {SETTLEMENT_MODES.map((option) => (
              <option key={option} value={option}>
                {t(`admin.finance.mode.${option}`)}
              </option>
            ))}
          </select>
        </div>
        {mode === 'PARTIAL' && (
          <div className={shared.field}>
            <label htmlFor="settle-paid">{t('admin.finance.settle.received')}</label>
            <input
              id="settle-paid"
              inputMode="numeric"
              autoComplete="off"
              value={draft.paid}
              aria-invalid={problem === PROBLEM_TEXT.amount}
              aria-describedby={problem === PROBLEM_TEXT.amount ? 'settle-problem' : undefined}
              onChange={(event) => type({ paid: event.target.value })}
            />
          </div>
        )}
        {mode !== 'CREDIT' && (
          <>
            <div className={shared.field}>
              <label htmlFor="settle-method">{t('admin.finance.settle.method')}</label>
              <select
                id="settle-method"
                value={draft.method}
                onChange={(event) => type({ method: event.target.value as PaymentMethod })}
              >
                {PAYMENT_METHODS.map((option) => (
                  <option key={option} value={option}>
                    {t(`admin.finance.method.${option}`)}
                  </option>
                ))}
              </select>
            </div>
            <div className={shared.field}>
              <label htmlFor="settle-time">{t('admin.finance.settle.time')}</label>
              <input
                id="settle-time"
                type="datetime-local"
                value={draft.receivedAt}
                aria-invalid={problem === PROBLEM_TEXT.time || problem === PROBLEM_TEXT.future}
                aria-describedby={
                  problem && problem !== PROBLEM_TEXT.amount ? 'settle-problem' : undefined
                }
                onChange={(event) => type({ receivedAt: event.target.value })}
              />
            </div>
          </>
        )}
      </div>
      {problem && (
        <p id="settle-problem" className={shared.problem}>
          {t(problem)}
        </p>
      )}
      <div className={shared.actions}>
        <button type="submit" className={shared.primary}>
          {t('admin.finance.settle.review')}
        </button>
      </div>
    </form>
  )
}
