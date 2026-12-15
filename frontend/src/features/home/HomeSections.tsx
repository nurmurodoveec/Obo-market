import { Link } from 'react-router-dom'
import { useSession } from '@/features/auth/session'
import type { Product } from '@/features/catalog/model'
import { localizedName, priceOf } from '@/features/catalog/pack'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { formatUzs } from '@/shared/lib/money'
import { Skeleton } from '@/shared/ui/states'
import { entryQrPath, ENTRY_QR, QUIET_ZONE } from './entryQr'
import styles from './HomeSections.module.css'

interface SeasonPicksProps {
  /** The season's own headline and text, already in the visitor's language. */
  title: string
  text: string
  /** Two seasonal light colours, the same ones the hero uses. */
  light: readonly [string, string]
  /** Up to four products to put forward; undefined while the catalog is loading. */
  picks: Product[] | undefined
  /** Photos for the feature card, largest first. */
  photos: string[]
}

/** The season's feature card beside four products to start with, and the wholesale invitation. */
export function SeasonPicks({ title, text, light, picks, photos }: SeasonPicksProps) {
  const { t, lang } = useI18n()
  const session = useSession()
  const user = session.data?.user
  return (
    <section className={styles.bento} aria-label={t('home.seasonLabel')}>
      <Link to="/catalog" className={styles.feature}>
        <span className={styles.featureLight} style={{ background: 'var(--color-accent)' }} />
        <span className={styles.featureLight} style={{ background: light[0] }} />
        <span className={styles.featureLabel}>{t('home.seasonLabel')}</span>
        <strong>{title}</strong>
        <span className={styles.featureText}>{text}</span>
        <span className={styles.featureCta}>{t('cart.toCatalog')}</span>
        {photos[1] && <img src={photos[1]} alt="" loading="lazy" decoding="async" />}
        {photos[0] && <img src={photos[0]} alt="" loading="lazy" decoding="async" />}
      </Link>
      <div className={styles.side}>
        {!picks && [0, 1, 2, 3].map((n) => <Skeleton key={n} className={styles.pick} />)}
        {picks?.map((product) => (
          <Link key={product.id} to={`/product/${product.id}`} className={`glass ${styles.pick}`}>
            {/* No photo, no frame: an empty white square would read as a broken picture. */}
            {product.imageUrl && (
              <span className={styles.pickArt}>
                <img src={product.imageUrl} alt="" loading="lazy" decoding="async" />
              </span>
            )}
            <span className={styles.pickBody}>
              <b>{localizedName(product, lang)}</b>
              <i>
                {product.packType === 'A'
                  ? t('pack.A', {
                      blocks: product.blocksPerBox ?? 0,
                      pieces: product.piecesPerBlock ?? 0,
                    })
                  : t('pack.B', { pieces: product.piecesPerBox })}
              </i>
              <strong>
                {formatUzs(priceOf(product, 'BOX'))} {t('currency')}
              </strong>
            </span>
          </Link>
        ))}
        {/* Shown to everyone who does not buy at wholesale prices yet. */}
        {session.data !== undefined && !user?.wholesaleApproved && (
          <div className={styles.wholesale}>
            <div>
              <strong>{t('home.wholesaleTitle')}</strong>
              <p>{t(user ? 'home.wholesalePending' : 'home.wholesaleText')}</p>
            </div>
            {!user && (
              <Link to="/register" className={styles.wholesaleCta}>
                {t('auth.register')}
              </Link>
            )}
          </div>
        )}
      </div>
    </section>
  )
}

const STEPS = [1, 2, 3] as const
const BENEFITS = [1, 2, 3, 4] as const

/** From finding a product to ordering it, in three steps. */
export function HowItWorks() {
  const { t } = useI18n()
  return (
    <section aria-labelledby="home-how">
      <div className={styles.head}>
        <h2 id="home-how">{t('home.howTitle')}</h2>
        <Link to="/catalog">{t('nav.catalog')}</Link>
      </div>
      <ol className={styles.steps}>
        {STEPS.map((step) => (
          <li key={step} className="glass">
            <span className={styles.stepNumber} aria-hidden="true">
              0{step}
            </span>
            <h3>{t(`home.step.${step}.title` as MessageKey)}</h3>
            <p>{t(`home.step.${step}.text` as MessageKey)}</p>
          </li>
        ))}
      </ol>
    </section>
  )
}

/** What buying here is like, in four short lines. */
export function Benefits() {
  const { t } = useI18n()
  return (
    <section className={styles.benefits} aria-label={t('home.benefits')}>
      {BENEFITS.map((benefit) => (
        <div key={benefit}>
          <h3>{t(`home.benefit.${benefit}.title` as MessageKey)}</h3>
          <p>{t(`home.benefit.${benefit}.text` as MessageKey)}</p>
        </div>
      ))}
    </section>
  )
}

/** How packs work, and a QR code that opens the shop on a phone. */
export function StoreEntry() {
  const { t } = useI18n()
  const size = ENTRY_QR.length + QUIET_ZONE * 2
  return (
    <section className={`glass ${styles.entry}`} aria-labelledby="home-packs">
      <div>
        <h2 id="home-packs">{t('home.packTitle')}</h2>
        <p>{t('home.packText')}</p>
        <Link to="/catalog" className={styles.textLink}>
          {t('nav.catalog')}
        </Link>
      </div>
      <div className={styles.entryQr}>
        <svg
          viewBox={`0 0 ${size} ${size}`}
          role="img"
          aria-label={t('home.entryQr')}
          shapeRendering="crispEdges"
        >
          <rect width={size} height={size} />
          <path d={entryQrPath()} />
        </svg>
        <div>
          <h3>{t('home.entryQr')}</h3>
          <p>{t('home.entryQrText')}</p>
          <a href="https://obo.markets" className={styles.textLink}>
            obo.markets
          </a>
        </div>
      </div>
    </section>
  )
}
