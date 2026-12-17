import { useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { localizedName } from '@/features/catalog/pack'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { formatUzs } from '@/shared/lib/money'
import { Segmented } from '../../components/Segmented'
import shared from '../../Workspace.module.css'
import styles from '../Catalog.module.css'
import {
  checkProduct,
  draftOf,
  PACK_TYPES,
  piecesInBox,
  readAmount,
  readCount,
  UNITS_OF,
  type ManagedCategory,
  type ManagedProduct,
  type PackType,
  type ProductDraft,
  type ProductField,
  type ProductProblem,
} from '../model'

interface ProductFormProps {
  /** The product being edited; null for a new one. */
  stored: ManagedProduct | null
  categories: ManagedCategory[]
  pending: boolean
  error: MessageKey | null
  onSubmit: (draft: ProductDraft) => void
  /** Where "cancel" leads. */
  cancelTo: string
}

/** The id of the page's heading, which names the form. */
export const PRODUCT_TITLE_ID = 'product-title'

type TextField = Exclude<ProductField, 'packType' | 'allowedUnits' | 'active'>

/** Amounts are easier to check with their thousands apart. */
const spaced = (typed: string) => {
  const amount = readAmount(typed)
  return amount === null ? typed : formatUzs(amount)
}

function initialDraft(stored: ManagedProduct | null, categories: ManagedCategory[]) {
  const draft = draftOf(stored, categories.length === 1 ? categories[0]?.id : '')
  return {
    ...draft,
    retailBox: spaced(draft.retailBox),
    retailSmall: spaced(draft.retailSmall),
    wholesaleBox: spaced(draft.wholesaleBox),
    wholesaleSmall: spaced(draft.wholesaleSmall),
  }
}

/** A product's details, packaging and both price lists. */
export function ProductForm({
  stored,
  categories,
  pending,
  error,
  onSubmit,
  cancelTo,
}: ProductFormProps) {
  const { t, lang } = useI18n()
  const [draft, setDraft] = useState(() => initialDraft(stored, categories))
  /** What was wrong at the last attempt to save; shown until that field is put right. */
  const [problems, setProblems] = useState<ProductProblem[]>([])

  const set = <F extends ProductField>(field: F, value: ProductDraft[F]) => {
    setDraft((current) => ({ ...current, [field]: value }))
    setProblems((current) => current.filter((problem) => problem.field !== field))
  }
  const problemOf = (field: ProductField) => problems.find((problem) => problem.field === field)
  const typeA = draft.packType === 'A'
  const [, small] = UNITS_OF[draft.packType]
  const inBox = piecesInBox(draft)

  const choosePackType = (packType: PackType) => {
    // The smaller package is another one now, so its prices and the choice of packages start over.
    setDraft((current) => ({
      ...current,
      packType,
      retailSmall: '',
      wholesaleSmall: '',
      allowedUnits: [...UNITS_OF[packType]],
    }))
    setProblems([])
  }

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const found = checkProduct(draft, stored)
    setProblems(found)
    if (found.length === 0) return onSubmit(draft)
    document.getElementById(`product-${found[0]?.field}`)?.focus()
  }

  /** What one piece comes to when its price is worked out from the larger package. */
  const pieceFrom = (typed: string, pieces: number | null) => {
    const amount = readAmount(typed)
    if (amount === null || pieces === null) return null
    const piece = (amount * 2n + BigInt(pieces)) / (2n * BigInt(pieces))
    return piece > 0n ? formatUzs(piece) : null
  }

  const field = (
    name: TextField,
    label: string,
    extra: {
      hint?: string
      maxLength?: number
      numeric?: boolean
      money?: boolean
      readOnly?: boolean
      multiline?: boolean
    } = {},
  ) => {
    const problem = problemOf(name)
    const id = `product-${name}`
    const described = [problem && `${id}-problem`, extra.hint && `${id}-hint`]
      .filter(Boolean)
      .join(' ')
    const common = {
      id,
      value: draft[name],
      maxLength: extra.maxLength,
      readOnly: extra.readOnly,
      'aria-invalid': problem ? true : undefined,
      'aria-describedby': described || undefined,
    }
    return (
      <div className={shared.field}>
        <label htmlFor={id}>{label}</label>
        {extra.multiline ? (
          <textarea {...common} rows={3} onChange={(event) => set(name, event.target.value)} />
        ) : (
          <input
            {...common}
            inputMode={extra.numeric || extra.money ? 'numeric' : undefined}
            autoComplete="off"
            onChange={(event) => set(name, event.target.value)}
            onBlur={extra.money ? () => set(name, spaced(draft[name])) : undefined}
          />
        )}
        {problem && (
          <p id={`${id}-problem`} className={styles.problem}>
            {t(problem.message, problem.least ? { least: formatUzs(problem.least) } : {})}
          </p>
        )}
        {extra.hint && (
          <p id={`${id}-hint`} className={shared.hint}>
            {extra.hint}
          </p>
        )}
      </div>
    )
  }

  const tier = (name: 'retail' | 'wholesale') => {
    const piece = typeA
      ? pieceFrom(draft[`${name}Small`], readCount(draft.piecesPerBlock))
      : draft[`${name}Small`].trim()
        ? null
        : pieceFrom(draft[`${name}Box`], readCount(draft.piecesPerBox))
    return (
      <fieldset className={styles.tier}>
        <legend>{t(`admin.products.${name}`)}</legend>
        <div className={shared.fields}>
          {field(`${name}Box`, t('admin.product.price.BOX'), { money: true, maxLength: 26 })}
          {field(`${name}Small`, t(`admin.product.price.${small}`), {
            money: true,
            maxLength: 26,
          })}
        </div>
        {piece && (
          <p className={styles.computed}>{t('admin.product.pieceComes', { amount: piece })}</p>
        )}
      </fieldset>
    )
  }

  const categoryProblem = problemOf('categoryId')
  const unitsProblem = problemOf('allowedUnits')
  return (
    <form className={shared.form} onSubmit={submit} noValidate aria-labelledby={PRODUCT_TITLE_ID}>
      <fieldset className={styles.section}>
        <legend>{t('admin.product.section.main')}</legend>
        <div className={shared.fields}>
          {field('sku', t('admin.product.sku'), {
            maxLength: 80,
            readOnly: stored !== null,
            hint: t(stored ? 'admin.product.skuFixed' : 'admin.product.skuHint'),
          })}
          {field('barcode', t('admin.product.barcode'), { maxLength: 80, numeric: true })}
          <div className={shared.field}>
            <label htmlFor="product-categoryId">{t('admin.products.category')}</label>
            <select
              id="product-categoryId"
              className={styles.select}
              value={draft.categoryId}
              aria-invalid={categoryProblem ? true : undefined}
              aria-describedby={categoryProblem ? 'product-categoryId-problem' : undefined}
              onChange={(event) => set('categoryId', event.target.value)}
            >
              <option value="">{t('admin.product.chooseCategory')}</option>
              {categories.map((category) => (
                <option key={category.id} value={category.id}>
                  {category.active
                    ? localizedName(category, lang)
                    : t('admin.categories.hiddenName', { name: localizedName(category, lang) })}
                </option>
              ))}
            </select>
            {categoryProblem && (
              <p id="product-categoryId-problem" className={styles.problem}>
                {t(categoryProblem.message)}
              </p>
            )}
          </div>
        </div>
        <div className={shared.field}>
          <label className={shared.check}>
            <input
              type="checkbox"
              checked={draft.active}
              onChange={(event) => set('active', event.target.checked)}
            />
            <span>{t('admin.product.active')}</span>
          </label>
          <p className={shared.hint}>{t('admin.product.activeHint')}</p>
        </div>
      </fieldset>

      <fieldset className={styles.section}>
        <legend>{t('admin.product.section.names')}</legend>
        <p className={shared.hint}>{t('admin.catalog.namesHint')}</p>
        <div className={shared.fields}>
          {field('nameUz', t('admin.catalog.name.uz'), { maxLength: 240 })}
          {field('nameUzc', t('admin.catalog.name.uzc'), { maxLength: 240 })}
          {field('nameRu', t('admin.catalog.name.ru'), { maxLength: 240 })}
          {field('nameEn', t('admin.catalog.name.en'), { maxLength: 240 })}
        </div>
      </fieldset>

      <fieldset className={styles.section}>
        <legend>{t('admin.product.section.descriptions')}</legend>
        <div className={shared.fields}>
          {field('descriptionUz', t('admin.product.description.uz'), {
            maxLength: 4000,
            multiline: true,
          })}
          {field('descriptionRu', t('admin.product.description.ru'), {
            maxLength: 4000,
            multiline: true,
          })}
        </div>
      </fieldset>

      <fieldset className={styles.section}>
        <legend>{t('admin.product.section.pack')}</legend>
        <Segmented
          legend={t('admin.product.packType')}
          name="packType"
          value={draft.packType}
          options={PACK_TYPES.map((type) => ({
            value: type,
            label: t(`admin.product.packType.${type}`),
          }))}
          onChange={choosePackType}
        />
        <div className={shared.fields}>
          {typeA ? (
            <>
              {field('blocksPerBox', t('admin.product.blocksPerBox'), {
                numeric: true,
                maxLength: 10,
              })}
              {field('piecesPerBlock', t('admin.product.piecesPerBlock'), {
                numeric: true,
                maxLength: 10,
              })}
            </>
          ) : (
            field('piecesPerBox', t('admin.product.piecesPerBox'), { numeric: true, maxLength: 10 })
          )}
        </div>
        {typeA && inBox !== null && (
          <p className={styles.computed}>{t('admin.product.inBox', { pieces: inBox })}</p>
        )}
        <fieldset
          id="product-allowedUnits"
          tabIndex={-1}
          className={shared.group}
          aria-describedby={unitsProblem ? 'product-allowedUnits-problem' : undefined}
        >
          <legend className={shared.legend}>{t('admin.product.units')}</legend>
          {UNITS_OF[draft.packType].map((unit) => (
            <label key={unit} className={shared.check}>
              <input
                type="checkbox"
                checked={draft.allowedUnits.includes(unit)}
                onChange={(event) =>
                  set(
                    'allowedUnits',
                    event.target.checked
                      ? [...draft.allowedUnits, unit]
                      : draft.allowedUnits.filter((allowed) => allowed !== unit),
                  )
                }
              />
              <span>{t(`admin.product.unit.${unit}`)}</span>
            </label>
          ))}
          {unitsProblem && (
            <p id="product-allowedUnits-problem" className={styles.problem}>
              {t(unitsProblem.message)}
            </p>
          )}
        </fieldset>
      </fieldset>

      <fieldset className={styles.section}>
        <legend>{t('admin.product.section.prices')}</legend>
        {tier('retail')}
        {tier('wholesale')}
      </fieldset>

      {problems.length > 0 && (
        <p className={shared.error} role="alert">
          {t('admin.catalog.problem.summary')}
        </p>
      )}
      {error && problems.length === 0 && (
        <p className={shared.error} role="alert">
          {t(error)}
        </p>
      )}
      <div className={shared.actions}>
        <button type="submit" className={shared.primary} disabled={pending}>
          {pending ? t('auth.submitting') : t('admin.save')}
        </button>
        <Link to={cancelTo} className={shared.secondary}>
          {t('admin.cancel')}
        </Link>
      </div>
    </form>
  )
}
