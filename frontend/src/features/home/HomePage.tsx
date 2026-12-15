import { useEffect, useMemo, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { ProductCard } from '@/features/catalog/components/ProductCard'
import type { Product } from '@/features/catalog/model'
import { localizedName } from '@/features/catalog/pack'
import { useCategories, useProducts } from '@/features/catalog/queries'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { ErrorState, Skeleton } from '@/shared/ui/states'
import { Benefits, HowItWorks, SeasonPicks, StoreEntry } from './HomeSections'
import { SEASON_LIGHT, seasonOf, untilNewYear } from './season'
import { SEASON_COPY, type SeasonTextKey } from './seasonCopy'
import styles from './HomePage.module.css'

/** "NAME (FLAVOUR)" entries differ only by the bracketed part: show one card per family. */
function distinctFamilies(products: Product[]): Product[] {
  const seen = new Set<string>()
  return products.filter((product) => {
    const family = product.nameUz
      .replace(/[,(][^,(]*$/, '')
      .trim()
      .toLowerCase()
    if (seen.has(family)) return false
    seen.add(family)
    return true
  })
}

function Countdown() {
  const { t } = useI18n()
  const [now, setNow] = useState(() => new Date())
  useEffect(() => {
    const id = window.setInterval(() => setNow(new Date()), 1000)
    return () => window.clearInterval(id)
  }, [])
  const left = untilNewYear(now)
  const pad = (value: number) => String(value).padStart(2, '0')
  const cells = [
    [String(left.days), t('time.days')],
    [pad(left.hours), t('time.hours')],
    [pad(left.minutes), t('time.minutes')],
    [pad(left.seconds), t('time.seconds')],
  ] as const
  return (
    <div className={styles.countdown}>
      <p>{t('home.untilNewYear')}</p>
      <div role="timer" aria-label={t('home.untilNewYear')}>
        {cells.map(([value, unit]) => (
          <span key={unit} className="glass">
            <b>{value}</b>
            <i>{unit}</i>
          </span>
        ))}
      </div>
    </div>
  )
}

/** A slowly moving wall of real catalog photos. It pauses while it is off screen. */
function ProductWall({ images }: { images: string[] }) {
  const wall = useRef<HTMLDivElement>(null)
  const [visible, setVisible] = useState(true)
  const columns = useMemo(
    () =>
      Array.from({ length: 6 }, (_, column) =>
        Array.from({ length: 5 }, (_, row) => images[(column * 5 + row) % images.length] ?? ''),
      ),
    [images],
  )
  const enough = images.length >= 6
  useEffect(() => {
    const element = wall.current
    if (!element || typeof IntersectionObserver === 'undefined') return
    const observer = new IntersectionObserver(([entry]) =>
      setVisible(Boolean(entry?.isIntersecting)),
    )
    observer.observe(element)
    return () => observer.disconnect()
  }, [enough])
  if (!enough) return null
  return (
    <div ref={wall} className={styles.wall} data-paused={!visible} aria-hidden="true">
      <div className={styles.wallInner}>
        {columns.map((column, index) => (
          <div key={index} className={styles.wallColumn} data-reverse={index % 2 === 1}>
            {[...column, ...column].map((src, tile) => (
              <span key={tile}>
                <img src={src} alt="" decoding="async" />
              </span>
            ))}
          </div>
        ))}
      </div>
    </div>
  )
}

export function HomePage() {
  const { t, lang } = useI18n()
  const season = useMemo(() => seasonOf(new Date()), [])
  const text = (key: SeasonTextKey) => SEASON_COPY[season][key][lang]
  const products = useProducts({ limit: 60 })
  const categories = useCategories()
  const families = useMemo(() => distinctFamilies(products.data?.items ?? []), [products.data])
  const wallImages = useMemo(
    () => families.flatMap((product) => (product.imageUrl ? [product.imageUrl] : [])).slice(0, 30),
    [families],
  )
  // A category is shown with the photo of one of its own products.
  const categoryPhoto = useMemo(() => {
    const photos = new Map<string, string>()
    for (const product of products.data?.items ?? []) {
      if (product.imageUrl && !photos.has(product.categoryId)) {
        photos.set(product.categoryId, product.imageUrl)
      }
    }
    return photos
  }, [products.data])
  const [lightA, lightB] = SEASON_LIGHT[season]

  return (
    <>
      <section className={styles.hero} aria-labelledby="hero-title">
        <span
          className={styles.light}
          style={{
            left: '54%',
            top: '34%',
            width: 620,
            height: 620,
            background: 'var(--color-accent)',
            opacity: 'calc(0.62 * var(--light-strength))',
          }}
        />
        <span
          className={styles.light}
          style={{
            left: '-8%',
            top: '-22%',
            width: 560,
            height: 560,
            background: lightA,
            opacity: 'calc(0.5 * var(--light-strength))',
            animationDelay: '-5s',
          }}
        />
        <span
          className={styles.light}
          style={{
            left: '30%',
            top: '58%',
            width: 480,
            height: 480,
            background: lightB,
            opacity: 'calc(0.4 * var(--light-strength))',
            animationDelay: '-9s',
          }}
        />
        <ProductWall images={wallImages} />
        <div className={`page ${styles.heroInner}`}>
          <p className={styles.eyebrow}>{text('eyebrow')}</p>
          <h1 id="hero-title" className={styles.headline}>
            {text('lead')}
            <br />
            <span className={styles.shine}>{text('accent')}</span>
            <br />
            {text('tail')}
          </h1>
          <p className={styles.lead}>{text('text')}</p>
          <div className={styles.actions}>
            <Link to="/catalog" className={styles.primary}>
              {text('cta')}
            </Link>
            <Link to="/catalog" className={`glass ${styles.secondary}`}>
              {t('home.wholeCatalog')}
            </Link>
          </div>
          {season === 'newyear' && <Countdown />}
        </div>
      </section>

      {categories.data && categories.data.length > 0 && (
        <div className={styles.marquee} aria-hidden="true">
          <div>
            {[0, 1].flatMap((copy) =>
              categories.data.map((category, index) => (
                <span key={`${copy}-${category.id}`} data-solid={index % 3 === 1}>
                  {localizedName(category, lang)}
                </span>
              )),
            )}
          </div>
        </div>
      )}

      <div className={`page ${styles.sections}`}>
        <section aria-labelledby="home-categories">
          <div className={styles.sectionHead}>
            <h2 id="home-categories">{t('home.categories')}</h2>
            <Link to="/catalog">{t('home.all')}</Link>
          </div>
          {categories.isError && <ErrorState onRetry={() => void categories.refetch()} />}
          <div className={styles.categories}>
            {(categories.data ?? []).map((category) => (
              <Link
                key={category.id}
                to={`/catalog?cat=${category.id}`}
                className={`glass ${styles.category}`}
              >
                {categoryPhoto.has(category.id) && (
                  <span className={styles.categoryArt}>
                    <img
                      src={categoryPhoto.get(category.id)}
                      alt=""
                      loading="lazy"
                      decoding="async"
                    />
                  </span>
                )}
                <span>{localizedName(category, lang)}</span>
              </Link>
            ))}
            {categories.isPending &&
              [0, 1, 2, 3].map((n) => <Skeleton key={n} className={styles.category} />)}
          </div>
        </section>

        <SeasonPicks
          title={text('pick')}
          text={text('text')}
          light={[lightA, lightB]}
          picks={products.isPending ? undefined : families.slice(0, 4)}
          photos={wallImages}
        />

        {/* The first four products are put forward above; a small catalog has nothing left to list. */}
        {(products.isPending || products.isError || families.length > 4) && (
          <section aria-labelledby="home-featured">
            <div className={styles.sectionHead}>
              <h2 id="home-featured">{t('home.featured')}</h2>
              <Link to="/catalog">{t('home.all')}</Link>
            </div>
            {products.isError ? (
              <ErrorState onRetry={() => void products.refetch()} />
            ) : (
              <div className={styles.grid}>
                {products.isPending
                  ? [0, 1, 2, 3, 4].map((n) => <Skeleton key={n} className={styles.cardSkeleton} />)
                  : families
                      .slice(4, 16)
                      .map((product) => <ProductCard key={product.id} product={product} />)}
              </div>
            )}
          </section>
        )}

        <HowItWorks />
        <Benefits />
        <StoreEntry />

        <p className={styles.slogan}>
          {t('brand.slogan.lead')}
          <br />
          <span>{t('brand.slogan.emphasis')}</span>
        </p>
      </div>
    </>
  )
}
