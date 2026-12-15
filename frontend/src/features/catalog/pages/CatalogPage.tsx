import type { FormEvent } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { ProductCard } from '../components/ProductCard'
import { localizedName } from '../pack'
import { useCategories, useProducts } from '../queries'
import styles from './CatalogPage.module.css'

const PAGE_SIZE = 24

/** Catalog state lives in the URL (?cat=&q=&page=), so every view can be linked and reloaded. */
export function CatalogPage() {
  const { t, lang } = useI18n()
  const [params, setParams] = useSearchParams()
  const category = params.get('cat') ?? ''
  const query = params.get('q') ?? ''
  const page = /^[1-9][0-9]{0,5}$/.test(params.get('page') ?? '') ? Number(params.get('page')) : 1

  const categories = useCategories()
  const products = useProducts({ category, query, page, limit: PAGE_SIZE })
  const current = categories.data?.find((item) => item.id === category)
  const filtered = Boolean(category || query)

  const update = (patch: { cat?: string; q?: string; page?: number }) => {
    const next = { cat: category, q: query, page: 1, ...patch }
    const search = new URLSearchParams()
    if (next.cat) search.set('cat', next.cat)
    if (next.q) search.set('q', next.q)
    if (next.page > 1) search.set('page', String(next.page))
    setParams(search)
  }
  const submitSearch = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const value = new FormData(event.currentTarget).get('q')
    update({ q: typeof value === 'string' ? value.trim().slice(0, 200) : '' })
  }

  const title = current
    ? localizedName(current, lang)
    : query
      ? t('catalog.results')
      : t('catalog.title')
  const pagination = products.data?.pagination

  return (
    <div className={`page ${styles.catalog}`}>
      <header className={styles.heading}>
        <p className={styles.kicker}>{t('catalog.kicker')}</p>
        <h1>{title}</h1>
        <p className={styles.note}>
          {t('catalog.note')}
          {pagination && (
            <span aria-live="polite">{t('catalog.count', { count: pagination.total })}</span>
          )}
        </p>
      </header>

      <div className={styles.layout}>
        <nav className={styles.categories} aria-label={t('catalog.categories')}>
          <h2>{t('catalog.categories')}</h2>
          {categories.isError && <ErrorState onRetry={() => void categories.refetch()} />}
          <ul>
            <li>
              <button type="button" aria-pressed={!category} onClick={() => update({ cat: '' })}>
                {t('catalog.allCategories')}
              </button>
            </li>
            {(categories.data ?? []).map((item) => (
              <li key={item.id}>
                <button
                  type="button"
                  aria-pressed={item.id === category}
                  onClick={() => update({ cat: item.id })}
                >
                  {localizedName(item, lang)}
                </button>
              </li>
            ))}
          </ul>
        </nav>

        <section className={styles.results} aria-label={t('catalog.title')}>
          <form className={styles.search} role="search" onSubmit={submitSearch}>
            <label className="visually-hidden" htmlFor="catalog-search">
              {t('search.submit')}
            </label>
            <input
              id="catalog-search"
              type="search"
              name="q"
              // The field follows the URL: a new query in the address resets it.
              key={query}
              defaultValue={query}
              maxLength={200}
              placeholder={t('search.placeholder')}
            />
            <button type="submit">{t('search.submit')}</button>
          </form>

          {products.isError ? (
            <ErrorState onRetry={() => void products.refetch()} />
          ) : products.isPending ? (
            <div className={styles.grid} aria-busy="true">
              {Array.from({ length: 8 }, (_, index) => (
                <Skeleton key={index} className={styles.cardSkeleton} />
              ))}
            </div>
          ) : products.data.items.length === 0 ? (
            <EmptyState
              title={filtered ? t('catalog.emptySearch') : t('catalog.empty')}
              action={
                filtered && (
                  <button type="button" className={styles.pageButton} onClick={() => setParams({})}>
                    {t('catalog.clear')}
                  </button>
                )
              }
            />
          ) : (
            <>
              <div className={styles.grid}>
                {products.data.items.map((product) => (
                  <ProductCard key={product.id} product={product} />
                ))}
              </div>
              {pagination && pagination.totalPages > 1 && (
                <nav className={styles.pagination} aria-label={t('catalog.pagination')}>
                  <button
                    type="button"
                    className={styles.pageButton}
                    disabled={page <= 1}
                    onClick={() => update({ page: page - 1 })}
                  >
                    {t('catalog.previous')}
                  </button>
                  <span>
                    {page} / {pagination.totalPages}
                  </span>
                  <button
                    type="button"
                    className={styles.pageButton}
                    disabled={page >= pagination.totalPages}
                    onClick={() => update({ page: page + 1 })}
                  >
                    {t('catalog.next')}
                  </button>
                </nav>
              )}
            </>
          )}
        </section>
      </div>
    </div>
  )
}
