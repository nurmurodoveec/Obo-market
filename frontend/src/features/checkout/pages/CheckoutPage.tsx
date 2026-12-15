import { useRef, useState, type FormEvent } from 'react'
import { Link, Navigate, useNavigate } from 'react-router-dom'
import type { User } from '@/features/auth/model'
import { useSession } from '@/features/auth/session'
import type { ContextSource } from '@/features/cart/api'
import type { Quote, QuoteItem } from '@/features/cart/model'
import { useCartQuote, useCheckoutContext } from '@/features/cart/queries'
import { cart, useCartLines, type CartLine } from '@/features/cart/store'
import { useCurrentPayment } from '@/features/payment/queries'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { formatUzs } from '@/shared/lib/money'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import type { Attempt } from '../api'
import {
  DELIVERY_METHODS,
  fulfillmentProblems,
  METHOD_FIELDS,
  toFulfillment,
  type FulfillmentField,
  type FulfillmentForm,
} from '../model'
import { placeOrder, retryAttempt, type Outcome, type Refusal } from '../placeOrder'
import { readAttempt, writeAttempt, writePlacedOrder } from '../storage'
import styles from './CheckoutPage.module.css'

/** Where and to whom the order goes, and the button that places it. */
export function CheckoutPage() {
  const { t } = useI18n()
  const session = useSession()
  const lines = useCartLines()
  const { buyer, context } = useCheckoutContext()

  if (lines.length === 0) {
    return (
      <section className={`page ${styles.page}`}>
        <h1>{t('checkout.title')}</h1>
        <EmptyState
          title={t('cart.empty')}
          action={
            <Link to="/catalog" className={styles.link}>
              {t('cart.toCatalog')}
            </Link>
          }
        />
      </section>
    )
  }
  const user = session.data?.user ?? null
  return (
    <section className={`page ${styles.page}`}>
      <h1>{t('checkout.title')}</h1>
      {buyer === undefined && <Skeleton className={styles.loading} />}
      {buyer !== undefined && user !== null && user.role !== 'CUSTOMER' && (
        <EmptyState title={t('checkout.staff')} />
      )}
      {buyer !== undefined && (user === null || user.role === 'CUSTOMER') && (
        // Remounted when someone signs in or out, so one buyer's details never reach another.
        <Checkout key={buyer} buyer={buyer} user={user} lines={lines} context={context} />
      )}
    </section>
  )
}

interface CheckoutProps {
  buyer: string
  user: User | null
  lines: readonly CartLine[]
  context: ContextSource
}

const REFUSALS: Record<Exclude<Refusal, 'phone'>, MessageKey> = {
  expired: 'checkout.expired',
  busy: 'checkout.busy',
  qr: 'payment.availabilityChanged',
  failed: 'checkout.failed',
}

function Checkout({ buyer, user, lines, context }: CheckoutProps) {
  const { t } = useI18n()
  const navigate = useNavigate()
  const cartQuote = useCartQuote(lines)
  /** For a customer: whether they pay by QR first, and a payment step they already opened. */
  const payment = useCurrentPayment()
  const payFirst = payment.data?.qrEnabled === true
  const formRef = useRef<HTMLFormElement>(null)
  const [form, setForm] = useState<FulfillmentForm>({
    deliveryMethod: 'STORE',
    contactName: user?.displayName ?? '',
    contactPhone: user?.phone ?? '',
    carNumber: '',
    deliveryAddress: '',
    deliveryDetails: '',
    note: '',
  })
  const [problems, setProblems] = useState<Partial<Record<FulfillmentField, MessageKey>>>({})
  /** A quote that replaced what the buyer was looking at; they have to confirm it. */
  const [reviewed, setReviewed] = useState<Quote | null>(null)
  /** A submission whose result is not known; only it may be sent again. */
  const [attempt, setAttempt] = useState<Attempt | null>(() => readAttempt(buyer))
  const [notice, setNotice] = useState<MessageKey | null>(attempt ? 'checkout.unknown' : null)
  const [cartProblem, setCartProblem] = useState(false)
  const [working, setWorking] = useState(false)

  const shown = reviewed ?? cartQuote.data
  const locked = working || attempt !== null
  const remember = (next: Attempt | null) => writeAttempt(buyer, next)

  const change = (patch: Partial<FulfillmentForm>) => {
    setForm((current) => ({ ...current, ...patch }))
    setProblems({})
    setNotice(null)
  }

  const settle = (outcome: Outcome) => {
    setWorking(false)
    setCartProblem(outcome.kind === 'cart')
    setAttempt(outcome.kind === 'unknown' ? outcome.attempt : null)
    switch (outcome.kind) {
      case 'placed':
        writePlacedOrder(outcome.order)
        cart.clear()
        void navigate('/order/placed', { replace: true })
        return
      case 'changed':
        setReviewed(outcome.quote)
        setNotice('checkout.changed')
        return
      case 'cart':
        setReviewed(outcome.quote)
        setNotice('checkout.cartProblem')
        return
      case 'payment':
        void navigate(`/payment/${outcome.id}`, { replace: true })
        return
      case 'unknown':
        setNotice('checkout.unknown')
        return
      case 'refused':
        if (outcome.reason === 'phone') {
          setProblems({ contactPhone: 'checkout.invalidPhone' })
          setNotice(null)
          focusFirstProblem()
        } else {
          setNotice(REFUSALS[outcome.reason])
          if (outcome.reason === 'qr') void payment.refetch()
        }
    }
  }

  const focusFirstProblem = () =>
    requestAnimationFrame(() =>
      formRef.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus(),
    )

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (working || !shown || payment.isLoading) return
    if (attempt) {
      setWorking(true)
      void retryAttempt(attempt, context, remember).then(settle)
      return
    }
    const missing = fulfillmentProblems(form)
    setProblems(missing)
    if (Object.keys(missing).length > 0) {
      focusFirstProblem()
      return
    }
    setWorking(true)
    setNotice(null)
    void placeOrder({
      lines,
      fulfillment: toFulfillment(form),
      shown,
      context,
      payFirst,
      remember,
    }).then(settle)
  }

  const visible = (field: FulfillmentField) =>
    field === 'contactName' ||
    field === 'contactPhone' ||
    METHOD_FIELDS[form.deliveryMethod].includes(field)
  const optional = (field: FulfillmentField) =>
    !(field in fulfillmentProblems({ ...form, [field]: '' }))

  const textField = (field: FulfillmentField, maxLength: number, autoComplete: string) =>
    visible(field) && (
      <div className={styles.field}>
        <label htmlFor={`checkout-${field}`}>
          {t(`checkout.field.${field}`)}
          {optional(field) && <span> · {t('checkout.optional')}</span>}
        </label>
        <input
          id={`checkout-${field}`}
          name={field}
          type={field === 'contactPhone' ? 'tel' : 'text'}
          inputMode={field === 'contactPhone' ? 'tel' : undefined}
          autoComplete={autoComplete}
          maxLength={maxLength}
          value={form[field]}
          disabled={locked}
          aria-invalid={problems[field] ? true : undefined}
          aria-describedby={problems[field] ? `checkout-${field}-problem` : undefined}
          onChange={(event) => change({ [field]: event.target.value })}
        />
        {problems[field] && (
          <p id={`checkout-${field}-problem`} className={styles.problem}>
            {t(problems[field])}
          </p>
        )}
      </div>
    )

  // One payment step at a time: an open one is finished before another checkout starts.
  if (payment.data?.id && !attempt && !working) {
    return <Navigate to={`/payment/${payment.data.id}`} replace />
  }
  // Until it is known whether this customer pays first, the button cannot say what it does.
  const ready = shown !== undefined && !payment.isLoading

  return (
    <form ref={formRef} className={styles.layout} onSubmit={submit} noValidate>
      <div className={styles.card}>
        <fieldset className={styles.methods} disabled={locked}>
          <legend>{t('checkout.method')}</legend>
          {DELIVERY_METHODS.map((method) => (
            <label key={method} className={styles.method}>
              <input
                type="radio"
                name="deliveryMethod"
                value={method}
                checked={form.deliveryMethod === method}
                onChange={() => change({ deliveryMethod: method })}
              />
              <span>{t(`checkout.method.${method}`)}</span>
            </label>
          ))}
        </fieldset>
        <p className={styles.hint}>{t(`checkout.hint.${form.deliveryMethod}`)}</p>
        {textField('contactName', 160, 'name')}
        {textField('contactPhone', 32, 'tel')}
        {textField('carNumber', 40, 'off')}
        {textField('deliveryAddress', 1000, 'street-address')}
        {textField('deliveryDetails', 2000, 'off')}
        <div className={styles.field}>
          <label htmlFor="checkout-note">
            {t('checkout.field.note')}
            <span> · {t('checkout.optional')}</span>
          </label>
          <textarea
            id="checkout-note"
            name="note"
            rows={3}
            maxLength={2000}
            value={form.note}
            disabled={locked}
            onChange={(event) => change({ note: event.target.value })}
          />
        </div>
        <p className={styles.privacy}>{t('checkout.privacy')}</p>
      </div>

      <aside className={styles.card} aria-label={t('checkout.summary')}>
        <h2>{t('checkout.summary')}</h2>
        {cartQuote.isError && !shown && <ErrorState onRetry={() => void cartQuote.refetch()} />}
        {!shown && !cartQuote.isError && <Skeleton className={styles.loading} />}
        {shown && (
          <>
            <ul className={styles.lines}>
              {shown.items.map((item) => (
                <SummaryLine key={`${item.productId}:${item.unit}`} item={item} />
              ))}
            </ul>
            <p className={styles.total} aria-live="polite">
              <span>{t('cart.total')}</span>
              <strong>
                {formatUzs(shown.totalUzs)} {t('currency')}
              </strong>
            </p>
          </>
        )}
        {notice && (
          <p className={styles.notice} role="alert">
            {t(notice)}
          </p>
        )}
        {cartProblem || shown?.items.some((item) => item.status !== 'AVAILABLE') ? (
          <Link to="/cart" className={styles.submit}>
            {t('checkout.fixCart')}
          </Link>
        ) : (
          <button type="submit" className={styles.submit} disabled={working || !ready}>
            {working
              ? t('checkout.submitting')
              : attempt
                ? t('checkout.retry')
                : reviewed
                  ? t('checkout.confirmChanged')
                  : payFirst
                    ? t('payment.confirmCart')
                    : t('checkout.submit')}
          </button>
        )}
        <p className={styles.privacy}>{t(payFirst ? 'payment.nextStep' : 'order.notPayment')}</p>
      </aside>
    </form>
  )
}

function SummaryLine({ item }: { item: QuoteItem }) {
  const { t, lang } = useI18n()
  const name = (lang === 'ru' ? item.nameRu : item.nameUz) ?? item.nameUz ?? item.nameRu
  return (
    <li data-unavailable={item.status !== 'AVAILABLE' || undefined}>
      <span className={styles.lineName}>{name ?? t('cart.unavailable')}</span>
      <span className={styles.lineMeta}>
        {item.quantity} × {t(`unit.${item.unit}`)}
      </span>
      <strong>
        {item.lineTotalUzs
          ? `${formatUzs(item.lineTotalUzs)} ${t('currency')}`
          : t(item.status === 'UNSUPPORTED_UNIT' ? 'cart.unsupportedUnit' : 'cart.unavailable')}
      </strong>
    </li>
  )
}
