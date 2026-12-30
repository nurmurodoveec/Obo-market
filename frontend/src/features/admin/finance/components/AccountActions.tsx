import { useState } from 'react'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import shared from '../../Workspace.module.css'
import { adjustmentRecording, debtPaymentRecording, openingRecording } from '../api'
import {
  debtPaymentOf,
  movementOf,
  PAYMENT_METHODS,
  shopClock,
  type CustomerAccount,
  type DebtPaymentDraft,
  type MovementDraft,
} from '../model'
import { useOrderFinance } from '../queries'
import { ChoiceField, RecordingFlow, TextField, type Reviewed } from './RecordingFlow'

type Action = 'opening' | 'payment' | 'adjustment'

/**
 * What the administrator can record about a customer's debt: what they owed before these records
 * began (once), a payment of what they owe, and an adjustment. One form at a time.
 */
export function AccountActions({ account }: { account: CustomerAccount }) {
  const { t } = useI18n()
  const [open, setOpen] = useState<Action | null>(null)
  const [recorded, setRecorded] = useState(false)
  const start = (action: Action) => {
    setRecorded(false)
    setOpen(action)
  }
  const close = (done: boolean) => {
    setOpen(null)
    setRecorded(done)
  }
  return (
    <section className={shared.card} aria-labelledby="account-actions">
      <h2 id="account-actions">{t('admin.finance.actions.title')}</h2>
      {recorded && (
        <p className={shared.hint} role="status">
          {t('admin.finance.recorded')}
        </p>
      )}
      {open === null && (
        <div className={shared.actions}>
          {account.balanceUzs !== '0' && (
            <button type="button" className={shared.primary} onClick={() => start('payment')}>
              {t('admin.finance.pay.title')}
            </button>
          )}
          <button type="button" className={shared.secondary} onClick={() => start('adjustment')}>
            {t('admin.finance.adjust.title')}
          </button>
          {!account.openingRecorded && (
            <button type="button" className={shared.secondary} onClick={() => start('opening')}>
              {t('admin.finance.opening.title')}
            </button>
          )}
        </div>
      )}
      {open === 'payment' && <PaymentForm account={account} onClose={close} />}
      {open === 'adjustment' && <MovementForm account={account} onClose={close} />}
      {open === 'opening' && <MovementForm account={account} opening onClose={close} />}
    </section>
  )
}

/** A debt from before these records, or an adjustment: an amount and why. */
function MovementForm({
  account,
  opening = false,
  onClose,
}: {
  account: CustomerAccount
  opening?: boolean
  onClose: (recorded: boolean) => void
}) {
  const { t } = useI18n()
  const [draft, setDraft] = useState<MovementDraft>({ amount: '', less: false, reason: '' })
  const som = (amount: string) => `${formatUzs(amount)} ${t('currency')}`
  const check = () => {
    const checked = movementOf(draft, account.balanceUzs)
    if (checked.problem) return checked
    const less = checked.amountUzs.startsWith('-')
    return {
      rows: [
        [
          'admin.finance.form.change',
          `${less ? '−' : '+'}${som(less ? checked.amountUzs.slice(1) : checked.amountUzs)}`,
        ],
        ['admin.finance.form.debtAfter', som(checked.afterUzs)],
        ['admin.finance.form.reason', checked.reason],
      ] satisfies Reviewed['rows'],
      recording: (operationId: string) =>
        (opening ? openingRecording : adjustmentRecording)(account.customer, checked, operationId),
    }
  }
  return (
    <RecordingFlow
      title={opening ? 'admin.finance.opening.title' : 'admin.finance.adjust.title'}
      check={check}
      onClose={onClose}
    >
      {(problemOf) => (
        <>
          {!opening && (
            <ChoiceField
              label="admin.finance.adjust.direction"
              value={draft.less ? 'LESS' : 'MORE'}
              options={[
                ['MORE', t('admin.finance.adjust.MORE')],
                ['LESS', t('admin.finance.adjust.LESS')],
              ]}
              onChange={(direction) => setDraft({ ...draft, less: direction === 'LESS' })}
            />
          )}
          <TextField
            label="admin.finance.form.amount"
            kind="amount"
            value={draft.amount}
            problem={problemOf('amount')}
            onChange={(amount) => setDraft({ ...draft, amount })}
          />
          <TextField
            label="admin.finance.form.reason"
            value={draft.reason}
            problem={problemOf('reason')}
            onChange={(reason) => setDraft({ ...draft, reason })}
          />
        </>
      )}
    </RecordingFlow>
  )
}

/**
 * A payment of what the customer owes. It can count towards one of their orders that the
 * movements shown say were put on the debt, and is then no more than is unpaid of that order.
 */
function PaymentForm({
  account,
  onClose,
}: {
  account: CustomerAccount
  onClose: (recorded: boolean) => void
}) {
  const { t } = useI18n()
  const [draft, setDraft] = useState<DebtPaymentDraft>(() => ({
    amount: '',
    method: 'CASH',
    receivedAt: shopClock(new Date()),
    reason: '',
    orderId: '',
  }))
  const orders = new Map(
    account.entries.flatMap((entry) =>
      entry.kind === 'CHARGE' && entry.order ? [[entry.order.id, entry.order.number]] : [],
    ),
  )
  const order = useOrderFinance(draft.orderId, draft.orderId !== '')
  const left = draft.orderId && order.data ? order.data.remainingUzs : null
  const som = (amount: string) => `${formatUzs(amount)} ${t('currency')}`
  const check = () => {
    const checked = debtPaymentOf(draft, account.balanceUzs, left, new Date())
    if (checked.problem) return checked
    const { payment } = checked
    const rows: Reviewed['rows'] = [
      ['admin.finance.settle.received', som(payment.amountUzs)],
      ['admin.finance.settle.method', t(`admin.finance.method.${payment.method}`)],
      ['admin.finance.settle.time', formatDateTime(payment.receivedAt)],
    ]
    if (payment.orderId)
      rows.push(['admin.finance.pay.forOrder', orders.get(payment.orderId) ?? ''])
    rows.push(['admin.finance.form.debtAfter', som(checked.afterUzs)])
    if (payment.reason) rows.push(['admin.finance.form.note', payment.reason])
    return {
      rows,
      recording: (operationId: string) =>
        debtPaymentRecording(account.customer, payment, operationId),
    }
  }
  return (
    <RecordingFlow title="admin.finance.pay.title" check={check} onClose={onClose}>
      {(problemOf) => (
        <>
          <TextField
            label="admin.finance.form.amount"
            kind="amount"
            value={draft.amount}
            problem={problemOf('amount')}
            onChange={(amount) => setDraft({ ...draft, amount })}
          />
          <ChoiceField
            label="admin.finance.settle.method"
            value={draft.method}
            options={PAYMENT_METHODS.map((method) => [method, t(`admin.finance.method.${method}`)])}
            onChange={(method) => setDraft({ ...draft, method })}
          />
          <TextField
            label="admin.finance.settle.time"
            kind="time"
            value={draft.receivedAt}
            problem={problemOf('time')}
            onChange={(receivedAt) => setDraft({ ...draft, receivedAt })}
          />
          {orders.size > 0 && (
            <ChoiceField
              label="admin.finance.pay.order"
              value={draft.orderId}
              options={[['', t('admin.finance.pay.noOrder')], ...orders]}
              problem={problemOf('order')}
              onChange={(orderId) => setDraft({ ...draft, orderId })}
            >
              {left !== null && (
                <p className={shared.hint}>
                  {t('admin.finance.pay.orderLeft', { amount: som(left) })}
                </p>
              )}
            </ChoiceField>
          )}
          <TextField
            label="admin.finance.form.note"
            value={draft.reason}
            problem={problemOf('reason')}
            onChange={(reason) => setDraft({ ...draft, reason })}
          />
        </>
      )}
    </RecordingFlow>
  )
}
