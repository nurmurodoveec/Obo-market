import { Link } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatDateTime } from '@/shared/lib/date'
import { formatUzs } from '@/shared/lib/money'
import type { OrderSummary } from '../model'
import styles from '../pages/OrdersPage.module.css'

/** One order in a list, as a link to its page. Meant to sit inside a `<ul>`. */
export function OrderRow({ order }: { order: OrderSummary }) {
  const { t } = useI18n()
  return (
    <li>
      <Link to={`/account/orders/${order.id}`} className={styles.row}>
        <span className={styles.when}>{formatDateTime(order.createdAt)}</span>
        <span className={styles.status} data-status={order.status}>
          {t(`order.status.${order.status}`)}
        </span>
        {/* The last eight digits are enough to tell two of one's own orders apart. */}
        <span className={styles.number} aria-label={order.number}>
          {order.number.slice(0, 4)}…{order.number.slice(-8)}
        </span>
        <span className={styles.method}>{t(`checkout.method.${order.deliveryMethod}`)}</span>
        <strong className={styles.total}>
          {formatUzs(order.totalUzs)} {t('currency')}
        </strong>
      </Link>
    </li>
  )
}
