import { Fragment, type FormEvent } from 'react'
import { Link, Navigate, useLocation, useSearchParams } from 'react-router-dom'
import { localizedName } from '@/features/catalog/pack'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatUzs } from '@/shared/lib/money'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { Segmented } from '../../components/Segmented'
import { BackLink } from '../../ui/BackLink'
import { Chevron } from '../../ui/icons'
import shared from '../../Workspace.module.css'
import { useWorkspace } from '../../workspace'
import styles from '../Catalog.module.css'
import {
  normalizeProductFilter,
  ON_SALE_FILTERS,
  UNITS_OF,
  type ManagedProduct,
  type ProductFilter,
} from '../model'
import { readOutcome } from '../outcome'
import { useManagedCategories, useManagedProducts } from '../queries'

/** The filter lives in the address bar, so a list can be reloaded, bookmarked and sent on. */
function readFilter(params: URLSearchParams): ProductFilter {
  return normalizeProductFilter({
    query: params.get('q') ?? '',
    category: params.get('category'),
    onSale: ON_SALE_FILTERS.find((value) => value === params.get('active')) ?? 'all',
    page: Number(params.get('page')),
  })
}

function writeFilter(filter: ProductFilter): URLSearchParams {
  const { query, category, onSale, page } = normalizeProductFilter(filter)
  const params = new URLSearchParams()
  if (query) params.set('q', query)
  if (category) params.set('category', category)
  if (onSale !== 'all') params.set('active', onSale)
  if (page > 1) params.set('page', String(page))
  return params
}

/** Every product of the shop, on sale or archived, for the administrator. */
export function ProductsPage() {
  const { t, lang } = useI18n()
  const { session } = useWorkspace()
  const [params, setParams] = useSearchParams()
  const location = useLocation()
  const filter = readFilter(params)
  const administrator = session.user.role === 'ADMIN'
  const products = useManagedProducts(filter, administrator)
  const categories = useManagedCategories(administrator)
  const outcome = readOutcome(location.state)

  if (!administrator) return <Navigate to="/admin" replace />

  const show = (patch: Partial<ProductFilter>) =>
    setParams(writeFilter({ ...filter, page: 1, ...patch }))
  const search = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const query = new FormData(event.currentTarget).get('q')
    show({ query: typeof query === 'string' ? query : '' })
  }
  const categoryName = (id: string) => {
    const category = categories.data?.find((candidate) => candidate.id === id)
    return category ? localizedName(category, lang) : null
  }
  const packaging = (product: ManagedProduct) =>
    product.packType === 'A'
      ? t('admin.products.pack.A', {
          blocks: product.blocksPerBox ?? 0,
          pieces: product.piecesPerBlock ?? 0,
        })
      : t('admin.products.pack.B', { pieces: product.piecesPerBox })
  /** Each price with its package, to be kept on one line however narrow the row is. */
  const priceList = (product: ManagedProduct, tier: 'retail' | 'wholesale') => {
    const prices = UNITS_OF[product.packType].flatMap((unit) => {
      const price = product.prices[tier][unit]
      return price ? [`${formatUzs(price)} ${t('currency')} / ${t(`unit.${unit}`)}`] : []
    })
    return prices.length > 0 ? prices : [t('admin.products.noPrice')]
  }

  const list = products.data
  const page = filter.page
  // The form comes back to the list as it was left.
  const backTo = { from: location.search }
  return (
    <div className={shared.page}>
      <BackLink to="/admin" label={t('admin.title')} toTheSections />
      <div className={shared.head}>
        <h1>{t('admin.products.title')}</h1>
        <Link to="/admin/products/new" state={backTo} className={shared.primary}>
          {t('admin.products.create')}
        </Link>
      </div>
      <div className={shared.rows}>
        <Link to="/admin/products/import" state={backTo} className={shared.rowAction}>
          {t('admin.import.open')}
        </Link>
      </div>

      {outcome && (
        <p className={styles.status} role="status">
          {t(`admin.products.outcome.${outcome.kind}`, { name: outcome.name })}
        </p>
      )}

      <div className={shared.filters}>
        <form className={shared.search} role="search" onSubmit={search}>
          <input
            key={filter.query}
            name="q"
            type="search"
            maxLength={200}
            defaultValue={filter.query}
            placeholder={t('admin.products.search')}
            aria-label={t('admin.products.search')}
          />
          <button type="submit">{t('search.submit')}</button>
        </form>
        <select
          className={styles.select}
          aria-label={t('admin.products.category')}
          value={filter.category ?? ''}
          onChange={(event) => show({ category: event.target.value || null })}
        >
          <option value="">{t('admin.products.anyCategory')}</option>
          {categories.data?.map((category) => (
            <option key={category.id} value={category.id}>
              {category.active
                ? localizedName(category, lang)
                : t('admin.categories.hiddenName', { name: localizedName(category, lang) })}
            </option>
          ))}
        </select>
        <Segmented
          legend={t('admin.products.onSale.legend')}
          name="onSale"
          value={filter.onSale}
          options={ON_SALE_FILTERS.map((value) => ({
            value,
            label: t(`admin.products.onSale.${value}`),
          }))}
          onChange={(onSale) => show({ onSale })}
        />
      </div>

      {products.isPending && <Skeleton className={shared.loading} />}
      {products.isError && !list && <ErrorState onRetry={() => void products.refetch()} />}
      {list && (
        <>
          <p className={shared.count} aria-live="polite">
            {t('admin.products.count', { count: list.pagination.total })}
          </p>
          {list.items.length === 0 && <EmptyState title={t('admin.products.empty')} />}
          {list.items.length > 0 && (
            <ul className={shared.list}>
              {list.items.map((product) => (
                <li key={product.id} className={styles.item}>
                  <Link
                    to={`/admin/products/${product.id}`}
                    state={backTo}
                    className={styles.product}
                    data-muted={!product.active}
                    aria-labelledby={`product-${product.id}`}
                    aria-describedby={`product-${product.id}-facts`}
                  >
                    {product.imageUrl && (
                      <img
                        className={styles.thumb}
                        src={product.imageUrl}
                        alt=""
                        width={56}
                        height={56}
                        loading="lazy"
                      />
                    )}
                    <span className={styles.about}>
                      <b id={`product-${product.id}`}>{localizedName(product, lang)}</b>
                      <span id={`product-${product.id}-facts`} className={styles.facts}>
                        {/* The spaces between the parts keep them words when read as one description. */}
                        {!product.active && (
                          <span className={styles.archived}>{t('admin.products.archived')}</span>
                        )}{' '}
                        <span>
                          {[product.sku, categoryName(product.categoryId), packaging(product)]
                            .filter(Boolean)
                            .join(' · ')}
                        </span>{' '}
                        <span className={styles.tiers}>
                          {(['retail', 'wholesale'] as const).map((tier) => (
                            <Fragment key={tier}>
                              <span>{t(`admin.products.${tier}`)}:</span>{' '}
                              <span className={styles.amounts}>
                                {priceList(product, tier).map((price) => (
                                  <Fragment key={price}>
                                    <span>{price}</span>{' '}
                                  </Fragment>
                                ))}
                              </span>{' '}
                            </Fragment>
                          ))}
                        </span>
                      </span>
                    </span>
                    <span className={styles.chevron}>
                      <Chevron />
                    </span>
                  </Link>
                </li>
              ))}
            </ul>
          )}
          {list.pagination.totalPages > 1 && (
            <nav className={shared.pagination} aria-label={t('catalog.pagination')}>
              <button type="button" disabled={page <= 1} onClick={() => show({ page: page - 1 })}>
                {t('catalog.previous')}
              </button>
              <span>
                {page} / {list.pagination.totalPages}
              </span>
              <button
                type="button"
                disabled={page >= list.pagination.totalPages}
                onClick={() => show({ page: page + 1 })}
              >
                {t('catalog.next')}
              </button>
            </nav>
          )}
        </>
      )}
    </div>
  )
}
