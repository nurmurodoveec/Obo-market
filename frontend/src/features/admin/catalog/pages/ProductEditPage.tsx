import { useState } from 'react'
import { Link, Navigate, useLocation, useNavigate, useParams } from 'react-router-dom'
import { localizedName } from '@/features/catalog/pack'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { ErrorState, Skeleton } from '@/shared/ui/states'
import { catalogErrorMessage, isCatalogOutOfDate } from '../../errors'
import shared from '../../Workspace.module.css'
import { useWorkspace } from '../../workspace'
import styles from '../Catalog.module.css'
import { ProductForm, PRODUCT_TITLE_ID } from '../components/ProductForm'
import { ProductImage } from '../components/ProductImage'
import type { ManagedProduct } from '../model'
import { readFrom, type Outcome } from '../outcome'
import {
  useDeleteProduct,
  useManagedCategories,
  useManagedProduct,
  useSaveProduct,
} from '../queries'

const isMissing = (error: unknown) =>
  error instanceof ApiError && (error.status === 404 || error.status === 400)

/** One product's form: a new product at `/admin/products/new`, a stored one at its id. */
export function ProductEditPage() {
  const { t, lang } = useI18n()
  const { session } = useWorkspace()
  const { id } = useParams()
  const navigate = useNavigate()
  const location = useLocation()
  const administrator = session.user.role === 'ADMIN'
  const product = useManagedProduct(id ?? '', administrator && id !== undefined)
  const categories = useManagedCategories(administrator)
  const save = useSaveProduct(session)
  const remove = useDeleteProduct(session)
  /**
   * The version of the product the form was opened on. A fresher copy arriving in the background
   * must not wipe what is being typed, so the form moves on to it only when told to.
   */
  const [opened, setOpened] = useState<ManagedProduct | null>(null)
  /** Goes up each time the form has to start over; a new picture alone does not restart it. */
  const [round, setRound] = useState(0)
  /** Said above the form when it had to start over because the product changed meanwhile. */
  const [notice, setNotice] = useState<MessageKey | null>(null)
  const [asking, setAsking] = useState(false)

  if (!administrator) return <Navigate to="/admin" replace />
  if (id !== undefined && opened === null && product.data && !product.isFetching) {
    setOpened(product.data)
  }

  const back = `/admin/products${readFrom(location.state)}`
  const leave = (kind: Outcome['kind'], name: string) =>
    navigate(back, { state: { outcome: { kind, name } satisfies Outcome } })
  /** A refusal that means "what you were looking at is gone or has changed". */
  const startOver = (error: unknown) => {
    if (!isCatalogOutOfDate(error)) return false
    if (error instanceof ApiError && error.code === 'NOT_FOUND') {
      void leave('gone', opened ? localizedName(opened, lang) : '')
      return true
    }
    setNotice(catalogErrorMessage(error))
    setAsking(false)
    save.reset()
    remove.reset()
    setOpened(null)
    setRound((current) => current + 1)
    return true
  }

  const title = t(id === undefined ? 'admin.product.new' : 'admin.product.editTitle')
  const head = (
    <>
      <Link to={back} className={shared.link}>
        {t('admin.product.back')}
      </Link>
      <div className={shared.head}>
        <h1 id={PRODUCT_TITLE_ID}>{title}</h1>
      </div>
    </>
  )

  if (id !== undefined && product.isError && !product.data) {
    return (
      <div className={shared.page}>
        {head}
        {isMissing(product.error) ? (
          <p className={shared.error} role="alert">
            {t('admin.product.missing')}
          </p>
        ) : (
          <ErrorState onRetry={() => void product.refetch()} />
        )}
      </div>
    )
  }
  if (categories.isError && !categories.data) {
    return (
      <div className={shared.page}>
        {head}
        <ErrorState onRetry={() => void categories.refetch()} />
      </div>
    )
  }
  if (!categories.data || (id !== undefined && opened === null)) {
    return (
      <div className={shared.page}>
        {head}
        {notice && (
          <p className={shared.error} role="alert">
            {t(notice)}
          </p>
        )}
        <Skeleton className={shared.loading} />
      </div>
    )
  }
  if (categories.data.length === 0) {
    return (
      <div className={shared.page}>
        {head}
        <p className={styles.status}>{t('admin.product.noCategories')}</p>
        <Link to="/admin/categories" className={shared.primary}>
          {t('admin.nav.categories')}
        </Link>
      </div>
    )
  }

  return (
    <div className={shared.page}>
      {head}
      {notice && (
        <p className={shared.error} role="alert">
          {t(notice)}
        </p>
      )}
      <div className={shared.card}>
        <ProductForm
          key={opened ? `${opened.id}-${round}` : 'new'}
          stored={opened}
          categories={categories.data}
          pending={save.isPending}
          error={save.isError ? catalogErrorMessage(save.error) : null}
          cancelTo={back}
          onSubmit={(draft) => {
            setNotice(null)
            save.mutate(
              { draft, stored: opened },
              {
                onSuccess: (saved) => void leave('saved', localizedName(saved, lang)),
                onError: startOver,
              },
            )
          }}
        />
      </div>

      {opened && (
        <ProductImage
          key={`${opened.id}-${round}`}
          product={opened}
          session={session}
          // The picture has its own version step; what is typed in the form stays as it is.
          onUploaded={setOpened}
          onOutOfDate={startOver}
        />
      )}

      {opened && !opened.active && (
        <section className={shared.card} aria-labelledby="product-delete">
          <h2 id="product-delete">{t('admin.product.delete')}</h2>
          <p className={shared.hint}>{t('admin.product.deleteHint')}</p>
          {remove.isError && (
            <p className={shared.error} role="alert">
              {t(catalogErrorMessage(remove.error))}
            </p>
          )}
          {asking ? (
            <div className={styles.confirm} role="group" aria-labelledby="product-delete-ask">
              <p id="product-delete-ask">
                {t('admin.product.deleteAsk', { name: localizedName(opened, lang) })}
              </p>
              <div className={shared.actions}>
                <button
                  type="button"
                  className={`${shared.secondary} ${styles.danger}`}
                  disabled={remove.isPending}
                  onClick={() =>
                    remove.mutate(opened, {
                      onSuccess: () => void leave('deleted', localizedName(opened, lang)),
                      onError: (error) => {
                        if (!startOver(error)) setAsking(false)
                      },
                    })
                  }
                >
                  {t('admin.catalog.deleteYes')}
                </button>
                <button type="button" className={shared.secondary} onClick={() => setAsking(false)}>
                  {t('admin.cancel')}
                </button>
              </div>
            </div>
          ) : (
            <div className={shared.actions}>
              <button
                type="button"
                className={`${shared.secondary} ${styles.danger}`}
                onClick={() => {
                  remove.reset()
                  setAsking(true)
                }}
              >
                {t('admin.product.delete')}
              </button>
            </div>
          )}
        </section>
      )}
    </div>
  )
}
