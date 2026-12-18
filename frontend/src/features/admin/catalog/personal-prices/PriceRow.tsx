import { localizedName } from '@/features/catalog/pack'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { formatUzs } from '@/shared/lib/money'
import { Badge, DisclosureRow } from '../../ui/DisclosureRow'
import shared from '../../Workspace.module.css'
import catalog from '../Catalog.module.css'
import { useManagedProduct } from '../queries'
import type { PersonalPrice } from './model'
import styles from './PersonalPrices.module.css'
import { PriceEntry } from './PriceEntry'

interface PriceRowProps {
  price: PersonalPrice
  open: boolean
  /** What is being done with the open row, once something is chosen. */
  doing: 'change' | 'withdraw' | null
  pending: boolean
  error: MessageKey | null
  onToggle: () => void
  onStart: (doing: 'change' | 'withdraw') => void
  /** @param name what the row goes by, for the message that follows */
  onChange: (amount: bigint, name: string) => void
  onWithdraw: (name: string) => void
  onCancel: () => void
}

/**
 * One agreed price. The row reads its product by itself: the list of prices names products only
 * by their ids, and a product read once is kept for the other rows and pages that need it.
 */
export function PriceRow(props: PriceRowProps) {
  const { t, lang } = useI18n()
  const { price, doing } = props
  const read = useManagedProduct(price.productId, true)
  const product = read.data
  const name = product
    ? localizedName(product, lang)
    : t(
        read.isPending
          ? 'admin.prices.product.reading'
          : read.error instanceof ApiError && read.error.status === 404
            ? 'admin.prices.product.gone'
            : 'admin.prices.product.unread',
      )
  const unit = t(`unit.${price.unit}`)
  const listed = product?.prices.wholesale[price.unit]
  const id = `price-${price.id}`

  return (
    <DisclosureRow
      id={id}
      name={name}
      open={props.open}
      onToggle={props.onToggle}
      about={
        <>
          {/* The spaces keep the parts apart when they are read out as one description. */}
          <span>{unit}</span>{' '}
          <Badge kind="accent">
            {formatUzs(price.priceUzs)} {t('currency')}
          </Badge>{' '}
          {listed && (
            <span className={styles.listed}>
              {t('admin.prices.listPrice', { price: formatUzs(listed) })}
            </span>
          )}
        </>
      }
    >
      {doing === 'change' && product ? (
        <>
          <h3 id={`${id}-change`} className={styles.panelTitle}>
            {t('admin.prices.change.title')}
          </h3>
          <PriceEntry
            id={id}
            labelledBy={`${id}-change`}
            product={product}
            unit={price.unit}
            agreed={price}
            saysWhatItReplaces={false}
            pending={props.pending}
            error={props.error}
            onSubmit={(amount) => props.onChange(amount, name)}
            onCancel={props.onCancel}
          />
        </>
      ) : doing === 'withdraw' ? (
        <div className={shared.confirm} role="group" aria-labelledby={`${id}-ask`}>
          <p id={`${id}-ask`}>{t('admin.prices.withdraw.ask', { name, unit })}</p>
          {props.error && (
            <p className={shared.error} role="alert">
              {t(props.error)}
            </p>
          )}
          <div className={shared.actions}>
            <button
              type="button"
              className={`${shared.secondary} ${catalog.danger}`}
              disabled={props.pending}
              onClick={() => props.onWithdraw(name)}
            >
              {props.pending ? t('auth.submitting') : t('admin.prices.action.withdraw')}
            </button>
            <button
              type="button"
              className={shared.secondary}
              disabled={props.pending}
              onClick={props.onCancel}
            >
              {t('admin.cancel')}
            </button>
          </div>
        </div>
      ) : (
        <div className={shared.rows}>
          {/* Without its product a price cannot be checked, only withdrawn. */}
          {product && (
            <button
              type="button"
              className={shared.rowAction}
              onClick={() => props.onStart('change')}
            >
              {t('admin.prices.action.change')}
            </button>
          )}
          <button
            type="button"
            className={shared.rowAction}
            data-danger="true"
            onClick={() => props.onStart('withdraw')}
          >
            {t('admin.prices.action.withdraw')}
          </button>
        </div>
      )}
    </DisclosureRow>
  )
}
