import { useId, useState, type FormEvent, type ReactNode } from 'react'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { financeErrorMessage } from '../../errors'
import shared from '../../Workspace.module.css'
import { useWorkspace } from '../../workspace'
import type { Recording } from '../api'
import styles from '../Finance.module.css'
import { isOutcomeUnknown, type FinanceProblem } from '../model'
import { UnknownOutcomeError, useRecord } from '../queries'

const PROBLEM_TEXT = {
  amount: 'admin.finance.problem.amount',
  reason: 'admin.finance.problem.reason',
  time: 'admin.finance.settle.problem.time',
  future: 'admin.finance.settle.problem.future',
  below: 'admin.finance.problem.below',
  overflow: 'admin.finance.error.MONEY_OVERFLOW',
  order: 'admin.finance.problem.order',
  orderUnknown: 'admin.finance.problem.orderUnknown',
  guest: 'admin.finance.error.GUEST_PAYMENT_CORRECTION_UNSUPPORTED',
  unchanged: 'admin.finance.error.PAYMENT_UNCHANGED',
} as const satisfies Record<FinanceProblem, MessageKey>

export type FieldName = 'amount' | 'reason' | 'time' | 'order'
/** The field a problem is said about; a payment with nothing changed has none at fault. */
const FIELD_OF: Record<FinanceProblem, FieldName | null> = {
  amount: 'amount',
  below: 'amount',
  overflow: 'amount',
  order: 'amount',
  guest: 'amount',
  reason: 'reason',
  time: 'time',
  future: 'time',
  orderUnknown: 'order',
  unchanged: null,
}

/** What was typed, checked: the lines to agree to and what to send under an operation's id. */
export interface Reviewed {
  rows: [label: MessageKey, value: string][]
  recording: (operationId: string) => Recording
}

/**
 * One recording from a form to the records: the fields, then what will be kept spelled out and
 * asked about, then sent. A refusal opens the form again on what was typed; an answer that never
 * came keeps what was agreed to, so the very same operation can be sent again.
 *
 * @param children the fields; given the id of the problem's text for the field it is about
 * @param onClose called with true once recorded, with false when given up
 */
export function RecordingFlow({
  title,
  check,
  onClose,
  children,
}: {
  title: MessageKey
  check: () => Reviewed | { problem: FinanceProblem }
  onClose: (recorded: boolean) => void
  children: (problemOf: (field: FieldName) => string | undefined) => ReactNode
}) {
  const { t } = useI18n()
  const { session } = useWorkspace()
  const record = useRecord(session)
  const problemId = useId()
  const [problem, setProblem] = useState<FinanceProblem | null>(null)
  // What is being confirmed, under the id it is sent with: the same id for every try of it.
  const [asking, setAsking] = useState<{ rows: Reviewed['rows']; recording: Recording } | null>(
    null,
  )
  const review = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    record.reset()
    const checked = check()
    if ('problem' in checked) {
      setProblem(checked.problem)
      return
    }
    setAsking({ rows: checked.rows, recording: checked.recording(crypto.randomUUID()) })
  }
  const confirm = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    // One at a time: a second request for the same operation would only be told to wait.
    if (!asking || record.isPending) return
    record.mutate(asking.recording, {
      onSuccess: () => onClose(true),
      onError: (error) => {
        if (error instanceof ApiError && !isOutcomeUnknown(error)) setAsking(null)
      },
    })
  }
  const lostAnswer = record.error instanceof UnknownOutcomeError
  const refusal = record.isError && (
    <p className={shared.error} role="alert">
      {t(lostAnswer ? 'admin.finance.error.unknownOutcome' : financeErrorMessage(record.error))}
    </p>
  )

  if (asking) {
    return (
      <form className={shared.confirm} onSubmit={confirm}>
        <h3>{t(title)}</h3>
        {refusal}
        <p>{t('admin.finance.form.question')}</p>
        <dl className={styles.review}>
          {asking.rows.map(([label, value]) => (
            <div key={label}>
              <dt>{t(label)}</dt>
              <dd>{value}</dd>
            </div>
          ))}
        </dl>
        <div className={shared.actions}>
          <button type="submit" className={shared.primary} disabled={record.isPending}>
            {t(lostAnswer ? 'admin.finance.settle.again' : 'admin.finance.settle.confirm')}
          </button>
          <button
            type="button"
            className={shared.secondary}
            disabled={record.isPending}
            onClick={() => {
              record.reset()
              setAsking(null)
            }}
          >
            {t('admin.finance.settle.back')}
          </button>
        </div>
      </form>
    )
  }

  return (
    <form
      className={styles.settlement}
      onSubmit={review}
      // Whatever is typed next, what was wrong with the last try is no longer said.
      onChange={() => setProblem(null)}
      noValidate
    >
      <h3>{t(title)}</h3>
      {refusal}
      <div className={shared.fields}>
        {children((field) => (problem && FIELD_OF[problem] === field ? problemId : undefined))}
      </div>
      {problem && (
        <p id={problemId} className={shared.problem}>
          {t(PROBLEM_TEXT[problem])}
        </p>
      )}
      <div className={shared.actions}>
        <button type="submit" className={shared.primary}>
          {t('admin.finance.settle.review')}
        </button>
        <button type="button" className={shared.secondary} onClick={() => onClose(false)}>
          {t('admin.finance.form.cancel')}
        </button>
      </div>
    </form>
  )
}

/** A field of one line: what it is above what is typed into it. */
export function TextField({
  label,
  value,
  onChange,
  problem,
  kind = 'text',
  disabled = false,
}: {
  label: MessageKey
  value: string
  onChange: (value: string) => void
  /** The id of the text that says what is wrong with this field, when something is. */
  problem?: string
  kind?: 'text' | 'amount' | 'time'
  disabled?: boolean
}) {
  const { t } = useI18n()
  const id = useId()
  return (
    <div className={shared.field}>
      <label htmlFor={id}>{t(label)}</label>
      <input
        id={id}
        type={kind === 'time' ? 'datetime-local' : 'text'}
        inputMode={kind === 'amount' ? 'numeric' : undefined}
        autoComplete="off"
        maxLength={kind === 'text' ? 2000 : undefined}
        value={value}
        disabled={disabled}
        aria-invalid={problem !== undefined}
        aria-describedby={problem}
        onChange={(event) => onChange(event.target.value)}
      />
    </div>
  )
}

/** A field with a few answers to pick one of. */
export function ChoiceField<T extends string>({
  label,
  value,
  options,
  onChange,
  problem,
  children,
}: {
  label: MessageKey
  value: T
  options: readonly (readonly [value: T, text: string])[]
  onChange: (value: T) => void
  problem?: string
  children?: ReactNode
}) {
  const { t } = useI18n()
  const id = useId()
  return (
    <div className={shared.field}>
      <label htmlFor={id}>{t(label)}</label>
      <select
        id={id}
        value={value}
        aria-invalid={problem !== undefined}
        aria-describedby={problem}
        onChange={(event) => onChange(event.target.value as T)}
      >
        {options.map(([option, text]) => (
          <option key={option} value={option}>
            {text}
          </option>
        ))}
      </select>
      {children}
    </div>
  )
}
