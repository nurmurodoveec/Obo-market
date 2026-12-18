import { useState, type FormEvent } from 'react'
import type { SaleUnit } from '@/features/catalog/model'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { formatUzs } from '@/shared/lib/money'
import shared from '../../Workspace.module.css'
import catalog from '../Catalog.module.css'
import type { ManagedProduct } from '../model'
import { readPrice, type PersonalPrice, type ReadPrice } from './model'

interface PriceEntryProps {
  /** Unique on the page: the field's parts are named from it. */
  id: string
  /** The id of the heading that names this form. */
  labelledBy: string
  product: ManagedProduct
  unit: SaleUnit
  /** What is agreed for this package now, if anything: saving replaces it. */
  agreed: PersonalPrice | null
  /** Whether to say that saving replaces a price; a form opened to change one need not. */
  saysWhatItReplaces: boolean
  pending: boolean
  /** Why the last attempt was refused by the API, if it was. */
  error: MessageKey | null
  onSubmit: (amount: bigint) => void
  onCancel: () => void
}

/**
 * One price being typed for one package of one product: the field, the listed price to compare
 * it with, and what is wrong with what was typed, said before the API has to.
 */
export function PriceEntry(props: PriceEntryProps) {
  const { t } = useI18n()
  const { id, product, unit, agreed } = props
  const [typed, setTyped] = useState(agreed ? formatUzs(agreed.priceUzs) : '')
  const [refused, setRefused] = useState<Extract<ReadPrice, { problem: string }> | null>(null)
  const listed = product.prices.wholesale[unit]

  const submit = (event: FormEvent) => {
    event.preventDefault()
    const read = readPrice(typed, product, unit)
    if ('problem' in read) return setRefused(read)
    setRefused(null)
    props.onSubmit(read.amount)
  }

  return (
    <form className={shared.form} onSubmit={submit} noValidate aria-labelledby={props.labelledBy}>
      <div className={shared.fields}>
        <div className={shared.field}>
          <label htmlFor={`${id}-amount`}>{t('admin.prices.price')}</label>
          <input
            id={`${id}-amount`}
            inputMode="numeric"
            autoComplete="off"
            maxLength={26}
            value={typed}
            onChange={(event) => setTyped(event.target.value)}
            aria-invalid={refused !== null}
            aria-describedby={`${id}-listed${refused ? ` ${id}-problem` : ''}`}
          />
          {refused && (
            <p id={`${id}-problem`} className={catalog.problem}>
              {t(refused.problem, 'least' in refused ? { least: formatUzs(refused.least) } : {})}
            </p>
          )}
        </div>
      </div>
      <p id={`${id}-listed`} className={shared.hint}>
        {listed
          ? t('admin.prices.listPrice', { price: formatUzs(listed) })
          : t('admin.prices.noListPrice')}
      </p>
      {props.saysWhatItReplaces && agreed && (
        <p className={shared.warning}>
          {t('admin.prices.replaces', { price: formatUzs(agreed.priceUzs) })}
        </p>
      )}
      {props.error && (
        <p className={shared.error} role="alert">
          {t(props.error)}
        </p>
      )}
      <div className={shared.actions}>
        <button type="submit" className={shared.primary} disabled={props.pending}>
          {props.pending ? t('auth.submitting') : t('admin.save')}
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
    </form>
  )
}
