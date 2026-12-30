import { useState } from 'react'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import shared from '../../Workspace.module.css'
import { correctionRecording } from '../api'
import {
  correctionOf,
  PAYMENT_METHODS,
  shownTime,
  type CorrectionDraft,
  type CorrectionGround,
  type Payment,
} from '../model'
import { ChoiceField, RecordingFlow, TextField } from './RecordingFlow'

/** What a correction of a payment is made on: see {@link CorrectionGround}. */
export interface Correcting extends CorrectionGround {
  /** The version of the customer's account, or of the order for a guest's payment. */
  expectedVersion: number
}

/**
 * Records what a payment really was: its amount, how and when it came. The payment itself stays as
 * written; when the amount differs, the customer's debt moves by the difference.
 */
export function PaymentCorrection({
  payment,
  ground,
  onClose,
}: {
  payment: Payment
  ground: Correcting
  onClose: (recorded: boolean) => void
}) {
  const { t } = useI18n()
  const [draft, setDraft] = useState<CorrectionDraft>(() => ({
    amount: formatUzs(payment.effectiveAmountUzs),
    method: payment.method,
    receivedAt: shownTime(payment),
    reason: '',
  }))
  const som = (amount: string) => `${formatUzs(amount)} ${t('currency')}`
  const check = () => {
    const checked = correctionOf(payment, draft, ground, new Date())
    if (checked.problem) return checked
    const { correction, movementUzs, afterUzs } = checked
    const rows: [MessageKey, string][] = [
      [
        'admin.finance.form.amount',
        `${formatUzs(payment.effectiveAmountUzs)} → ${som(correction.amountUzs)}`,
      ],
      ['admin.finance.settle.method', t(`admin.finance.method.${correction.method}`)],
      ['admin.finance.settle.time', formatDateTime(correction.receivedAt)],
    ]
    if (movementUzs !== '0') {
      const less = movementUzs.startsWith('-')
      rows.push([
        'admin.finance.form.change',
        `${less ? '−' : '+'}${som(less ? movementUzs.slice(1) : movementUzs)}`,
      ])
    }
    if (afterUzs !== null) rows.push(['admin.finance.form.debtAfter', som(afterUzs)])
    rows.push(['admin.finance.form.reason', correction.reason])
    return {
      rows,
      recording: (operationId: string) =>
        correctionRecording(payment, ground.expectedVersion, correction, operationId),
    }
  }
  return (
    <RecordingFlow title="admin.finance.correct.title" check={check} onClose={onClose}>
      {(problemOf) => (
        <>
          <TextField
            label="admin.finance.form.amount"
            kind="amount"
            value={draft.amount}
            disabled={ground.guest}
            problem={problemOf('amount')}
            onChange={(amount) => setDraft({ ...draft, amount })}
          />
          <ChoiceField
            label="admin.finance.settle.method"
            value={draft.method}
            options={PAYMENT_METHODS.map((method) => [method, t(`admin.finance.method.${method}`)])}
            onChange={(method) => setDraft({ ...draft, method })}
          >
            {ground.guest && (
              <p className={shared.hint}>
                {t('admin.finance.error.GUEST_PAYMENT_CORRECTION_UNSUPPORTED')}
              </p>
            )}
          </ChoiceField>
          <TextField
            label="admin.finance.settle.time"
            kind="time"
            value={draft.receivedAt}
            problem={problemOf('time')}
            onChange={(receivedAt) => setDraft({ ...draft, receivedAt })}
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
