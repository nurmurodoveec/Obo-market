import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { useSession } from '@/features/auth/session'
import { cart } from '@/features/cart/store'
import { OrderNumber } from '@/features/checkout/components/OrderNumber'
import { writePlacedOrder } from '@/features/checkout/storage'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { fetchPaymentCheckout, finalizePaymentCheckout } from '../api'
import { PAYMENT_RECIPIENT, qrImageUrl, type PaymentCheckout } from '../model'
import styles from './PaymentPage.module.css'

/** The payment step: what to pay, the QR to pay with, and the button that completes the order. */
export function PaymentPage() {
  const { t } = useI18n()
  const { id = '' } = useParams()
  const session = useSession()
  const customer = session.data?.user.role === 'CUSTOMER' ? session.data : null
  const step = useQuery({
    queryKey: ['payment', 'step', customer?.user.id, id],
    enabled: customer !== null,
    retry: false,
    queryFn: ({ signal }) => fetchPaymentCheckout(id, signal),
  })

  let content
  if (session.data === undefined) {
    content = <Skeleton className={styles.loading} />
  } else if (customer === null) {
    content = (
      <EmptyState
        title={t('payment.signIn')}
        action={
          <Link to="/login" className={styles.primary}>
            {t('auth.signIn')}
          </Link>
        }
      />
    )
  } else if (step.error instanceof ApiError && [400, 404].includes(step.error.status)) {
    content = <EmptyState title={t('state.notFound')} />
  } else if (step.isError) {
    content = <ErrorState onRetry={() => void step.refetch()} />
  } else if (!step.data) {
    content = <Skeleton className={styles.loading} />
  } else {
    content = <Step step={step.data} csrfToken={customer.csrfToken} />
  }
  return (
    <section className={`page ${styles.page}`}>
      <h1>{t('payment.title')}</h1>
      {content}
    </section>
  )
}

function Step({ step, csrfToken }: { step: PaymentCheckout; csrfToken: string }) {
  const { t, lang } = useI18n()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const finalize = useMutation({
    mutationFn: () => finalizePaymentCheckout(step.id, csrfToken),
    onSuccess: (order) => {
      writePlacedOrder(order)
      cart.clear()
      void queryClient.invalidateQueries({ queryKey: ['payment'] })
      void navigate('/order/placed', { replace: true })
    },
    // The step may have expired or been finished elsewhere: show it as it is now.
    onError: () => void queryClient.invalidateQueries({ queryKey: ['payment', 'step'] }),
  })
  const pending = step.status === 'PENDING'

  return (
    <div className={styles.layout}>
      <div className={styles.card}>
        {pending && step.asset && (
          <figure className={styles.qr}>
            <img
              src={qrImageUrl(step, step.asset.id)}
              alt={t('payment.qrAlt')}
              width={step.asset.width}
              height={step.asset.height}
            />
            <figcaption>
              <a href={qrImageUrl(step, step.asset.id)} target="_blank" rel="noreferrer">
                {t('payment.openImage')}
              </a>
              <a href={qrImageUrl(step, step.asset.id, 'download')}>{t('payment.download')}</a>
            </figcaption>
          </figure>
        )}
        {pending && step.asset && <p className={styles.text}>{t('payment.instructions')}</p>}
        {pending && !step.asset && (
          <p className={styles.notice} role="alert">
            {t('payment.unavailable')}
          </p>
        )}
        {step.status === 'EXPIRED' && (
          <p className={styles.notice} role="alert">
            {t('payment.expired')}
          </p>
        )}
      </div>

      <aside className={styles.card}>
        <p className={styles.status} data-status={step.status}>
          {t(`payment.status.${step.status}`)}
        </p>
        <div className={styles.amount}>
          <p>{t('payment.amount')}</p>
          <strong>
            {formatUzs(step.quote.totalUzs)} {t('currency')}
          </strong>
        </div>
        <dl className={styles.facts}>
          <div>
            <dt>{t('payment.recipient')}</dt>
            <dd>{PAYMENT_RECIPIENT}</dd>
          </div>
          <div>
            <dt>{t('order.number')}</dt>
            <dd className={styles.number}>
              <OrderNumber number={step.number} />
            </dd>
          </div>
          {pending && (
            <div>
              <dt>{t('payment.confirmBy')}</dt>
              <dd>{formatDateTime(step.expiresAt)}</dd>
            </div>
          )}
        </dl>
        <ul className={styles.lines} aria-label={t('checkout.summary')}>
          {step.quote.items.map((item) => (
            <li key={`${item.productId}:${item.unit}`}>
              <span>
                {(lang === 'ru' ? item.nameRu : item.nameUz) ?? item.nameUz ?? item.nameRu}
              </span>
              <span>
                {item.quantity} × {t(`unit.${item.unit}`)}
              </span>
            </li>
          ))}
        </ul>
        {finalize.isError && (
          <p className={styles.notice} role="alert">
            {t('checkout.failed')}
          </p>
        )}
        {step.status !== 'EXPIRED' && (
          <button
            type="button"
            className={styles.primary}
            disabled={finalize.isPending}
            onClick={() => finalize.mutate()}
          >
            {finalize.isPending
              ? t('checkout.submitting')
              : pending
                ? t('payment.final')
                : t('payment.viewOrder')}
          </button>
        )}
      </aside>
    </div>
  )
}
