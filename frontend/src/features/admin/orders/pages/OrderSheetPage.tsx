import { useParams } from 'react-router-dom'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import { ErrorState, Skeleton } from '@/shared/ui/states'
import { orderDeskErrorMessage } from '../../errors'
import { BackLink } from '../../ui/BackLink'
import shared from '../../Workspace.module.css'
import type { StaffOrder } from '../model'
import styles from '../Orders.module.css'
import { useOrderSheet } from '../queries'

/**
 * The sheet an order is gathered from and handed over with. The API gives it only for an order
 * that is confirmed and not cancelled. Printing it changes nothing.
 */
export function OrderSheetPage() {
  const { t } = useI18n()
  const { id = '' } = useParams()
  const sheet = useOrderSheet(id)
  const refused = sheet.error instanceof ApiError && sheet.error.status < 500

  return (
    <div className={shared.page}>
      <div className={styles.tools}>
        <BackLink to={`/admin/orders/${id}`} label={t('admin.orders.order')} />
        <div className={shared.head}>
          <h1>{t('admin.orders.sheet.title')}</h1>
          {sheet.data && (
            <button type="button" className={shared.primary} onClick={() => window.print()}>
              {t('admin.orders.sheet.print')}
            </button>
          )}
        </div>
      </div>
      {refused && (
        <p className={shared.error} role="alert">
          {t(orderDeskErrorMessage(sheet.error))}
        </p>
      )}
      {sheet.isError && !refused && <ErrorState onRetry={() => void sheet.refetch()} />}
      {sheet.isPending && <Skeleton className={shared.loading} />}
      {sheet.data && !sheet.isError && <Sheet order={sheet.data} />}
    </div>
  )
}

function Sheet({ order }: { order: StaffOrder }) {
  const { t, lang } = useI18n()
  const money = (amount: string) => `${formatUzs(amount)} ${t('currency')}`
  const place = [
    order.fulfillment.deliveryAddress,
    order.fulfillment.deliveryDetails,
    order.fulfillment.carNumber,
  ].filter(Boolean)
  return (
    <article className={styles.sheet}>
      <h1>
        {t('admin.orders.sheet.title')} · {order.number}
      </h1>
      <dl>
        <div>
          <dt>{t('order.placedAt')}</dt>
          <dd>{formatDateTime(order.createdAt)}</dd>
        </div>
        <div>
          <dt>{t('admin.orders.customer')}</dt>
          <dd>
            {order.customer?.displayName ?? order.fulfillment.contactName}
            {order.fulfillment.contactPhone && ` · ${order.fulfillment.contactPhone}`}
          </dd>
        </div>
        <div>
          <dt>{t('checkout.method')}</dt>
          <dd>
            {t(`checkout.method.${order.deliveryMethod}`)}
            {place.length > 0 && ` · ${place.join(', ')}`}
          </dd>
        </div>
        {order.requestedAt && (
          <div>
            <dt>{t('admin.orders.requestedAt')}</dt>
            <dd>{formatDateTime(order.requestedAt)}</dd>
          </div>
        )}
        {order.fulfillment.note && (
          <div>
            <dt>{t('checkout.field.note')}</dt>
            <dd>{order.fulfillment.note}</dd>
          </div>
        )}
      </dl>
      <div className={styles.tableWrap}>
        <table>
          <thead>
            <tr>
              <th scope="col">#</th>
              <th scope="col">{t('admin.orders.sheet.product')}</th>
              <th scope="col" className={styles.number}>
                {t('admin.orders.sheet.quantity')}
              </th>
              <th scope="col" className={styles.number}>
                {t('admin.orders.sheet.price')}
              </th>
              <th scope="col" className={styles.number}>
                {t('admin.orders.sheet.total')}
              </th>
              <th scope="col">{t('admin.orders.sheet.source')}</th>
            </tr>
          </thead>
          <tbody>
            {order.items.map((line) => (
              <tr key={line.position}>
                <td>{line.position}</td>
                <td>
                  {lang === 'ru' ? line.nameRu : line.nameUz}
                  <br />
                  {line.sku}
                </td>
                <td className={styles.number}>
                  {line.quantity} {t(`unit.${line.unit}`)}
                </td>
                <td className={styles.number}>{money(line.unitPriceUzs)}</td>
                <td className={styles.number}>{money(line.lineTotalUzs)}</td>
                <td>
                  {line.fulfillmentSource && t(`admin.orders.source.${line.fulfillmentSource}`)}
                </td>
              </tr>
            ))}
          </tbody>
          <tfoot>
            <tr>
              <th scope="row" colSpan={4}>
                {t('cart.total')}
              </th>
              <td className={styles.number}>
                <strong>{money(order.totalUzs)}</strong>
              </td>
              <td />
            </tr>
          </tfoot>
        </table>
      </div>
      <div className={styles.signatures}>
        <p>{t('admin.orders.sheet.shop')}</p>
        <p>{t('admin.orders.sheet.buyer')}</p>
      </div>
    </article>
  )
}
