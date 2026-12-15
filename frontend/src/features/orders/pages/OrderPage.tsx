import { useQuery } from '@tanstack/react-query'
import { Link, useParams } from 'react-router-dom'
import { OrderNumber } from '@/features/checkout/components/OrderNumber'
import { PAYMENT_RECIPIENT } from '@/features/payment/model'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { fetchOrder, fetchOrderQr } from '../api'
import { orderQrImageUrl, type OrderDetail } from '../model'
import { CustomerOnly } from '@/features/auth/components/CustomerOnly'
import styles from './OrdersPage.module.css'

/** One of the customer's orders, as it was agreed when it was placed. */
export function OrderPage() {
  const { t } = useI18n()
  return (
    <section className={`page ${styles.page}`}>
      <Link to="/account/orders" className={styles.back}>
        {t('orders.all')}
      </Link>
      <h1>{t('orders.order')}</h1>
      <CustomerOnly prompt="orders.signIn">
        {(session) => <Order customer={session.user.id} />}
      </CustomerOnly>
    </section>
  )
}

function Order({ customer }: { customer: string }) {
  const { t } = useI18n()
  const { id = '' } = useParams()
  const order = useQuery({
    queryKey: ['orders', customer, 'detail', id],
    retry: false,
    queryFn: ({ signal }) => fetchOrder(id, signal),
  })
  if (order.error instanceof ApiError && [400, 404].includes(order.error.status)) {
    return <EmptyState title={t('state.notFound')} />
  }
  if (order.isError) return <ErrorState onRetry={() => void order.refetch()} />
  if (!order.data) return <Skeleton className={styles.loading} />
  return <Details order={order.data} customer={customer} />
}

const DELIVERY_FIELDS = [
  ['contactName', 'checkout.field.contactName'],
  ['contactPhone', 'checkout.field.contactPhone'],
  ['carNumber', 'checkout.field.carNumber'],
  ['deliveryAddress', 'checkout.field.deliveryAddress'],
  ['deliveryDetails', 'checkout.field.deliveryDetails'],
  ['note', 'checkout.field.note'],
] as const satisfies ReadonlyArray<readonly [keyof OrderDetail['fulfillment'], MessageKey]>

function Details({ order, customer }: { order: OrderDetail; customer: string }) {
  const { t, lang } = useI18n()
  // The shop's QR pays for orders the customer placed themselves and that are still wanted.
  const payable = order.origin === 'CUSTOMER' && order.status !== 'CANCELLED'
  const qr = useQuery({
    queryKey: ['orders', customer, 'qr', order.id],
    enabled: payable,
    retry: false,
    queryFn: ({ signal }) => fetchOrderQr(order.id, signal),
  })
  const asset = qr.data?.available ? qr.data.asset : null

  return (
    <div className={styles.detail}>
      <div className={styles.card}>
        <div className={styles.head}>
          <span className={styles.status} data-status={order.status}>
            {t(`order.status.${order.status}`)}
          </span>
          {order.origin !== 'CUSTOMER' && (
            <span className={styles.byShop}>{t('orders.byShop')}</span>
          )}
        </div>
        <OrderNumber number={order.number} />
        <dl className={styles.facts}>
          <div>
            <dt>{t('order.placedAt')}</dt>
            <dd>{formatDateTime(order.createdAt)}</dd>
          </div>
          <div>
            <dt>{t('checkout.method')}</dt>
            <dd>{t(`checkout.method.${order.deliveryMethod}`)}</dd>
          </div>
          {DELIVERY_FIELDS.map(
            ([field, label]) =>
              order.fulfillment[field] && (
                <div key={field}>
                  <dt>{t(label)}</dt>
                  <dd>{order.fulfillment[field]}</dd>
                </div>
              ),
          )}
        </dl>
      </div>

      <div className={styles.card}>
        <h2>{t('orders.lines')}</h2>
        <ul className={styles.lines}>
          {order.items.map((item, index) => (
            <li key={index}>
              <span className={styles.lineName}>{lang === 'ru' ? item.nameRu : item.nameUz}</span>
              <span className={styles.lineMeta}>
                {item.quantity} × {t(`unit.${item.unit}`)} · {formatUzs(item.unitPriceUzs)}{' '}
                {t('currency')}
                {item.fulfilledQuantity > 0 &&
                  ` · ${t('orders.fulfilled', { count: item.fulfilledQuantity })}`}
              </span>
              <strong>
                {formatUzs(item.lineTotalUzs)} {t('currency')}
              </strong>
            </li>
          ))}
        </ul>
        <p className={styles.totalLine}>
          <span>{t('cart.total')}</span>
          <strong>
            {formatUzs(order.totalUzs)} {t('currency')}
          </strong>
        </p>
      </div>

      {asset && (
        <div className={`${styles.card} ${styles.qrCard}`}>
          <h2>{t('orders.payByQr')}</h2>
          <figure className={styles.qr}>
            <img
              src={orderQrImageUrl(order.id, asset.id)}
              alt={t('payment.qrAlt')}
              width={asset.width}
              height={asset.height}
            />
            <figcaption>
              <a href={orderQrImageUrl(order.id, asset.id)} target="_blank" rel="noreferrer">
                {t('payment.openImage')}
              </a>
              <a href={orderQrImageUrl(order.id, asset.id, 'download')}>{t('payment.download')}</a>
            </figcaption>
          </figure>
          <dl className={styles.facts}>
            <div>
              <dt>{t('payment.recipient')}</dt>
              <dd>{PAYMENT_RECIPIENT}</dd>
            </div>
            <div>
              <dt>{t('payment.amount')}</dt>
              <dd>
                {formatUzs(order.totalUzs)} {t('currency')}
              </dd>
            </div>
          </dl>
          <p className={styles.note}>{t('payment.instructions')}</p>
        </div>
      )}
    </div>
  )
}
