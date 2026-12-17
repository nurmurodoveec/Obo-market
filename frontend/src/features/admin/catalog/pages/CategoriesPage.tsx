import { useState } from 'react'
import { Link, Navigate } from 'react-router-dom'
import { localizedName } from '@/features/catalog/pack'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { catalogErrorMessage, isCatalogOutOfDate } from '../../errors'
import { BackLink } from '../../ui/BackLink'
import shared from '../../Workspace.module.css'
import { useWorkspace } from '../../workspace'
import styles from '../Catalog.module.css'
import { CategoryForm } from '../components/CategoryForm'
import type { ManagedCategory } from '../model'
import { useDeleteCategory, useManagedCategories, useSaveCategory } from '../queries'

/** How far apart new categories are put, so one can later be moved between two others. */
const SORT_STEP = 10

/** The categories products are shown in, for the administrator. */
export function CategoriesPage() {
  const { t, lang } = useI18n()
  const { session } = useWorkspace()
  const administrator = session.user.role === 'ADMIN'
  const categories = useManagedCategories(administrator)
  const save = useSaveCategory(session)
  const remove = useDeleteCategory(session)
  /** The category whose form is open: its id, 'new', or nothing. */
  const [open, setOpen] = useState<string | null>(null)
  /** The category the administrator is being asked about deleting. */
  const [asking, setAsking] = useState<string | null>(null)
  /** Said above the list: a form closed because its category changed, or a refused deletion. */
  const [notice, setNotice] = useState<MessageKey | null>(null)

  if (!administrator) return <Navigate to="/admin" replace />

  const close = () => {
    save.reset()
    setOpen(null)
  }
  const list = categories.data
  const nextSortOrder =
    Math.max(0, ...(list ?? []).map((category) => category.sortOrder)) + SORT_STEP
  const form = (category: ManagedCategory | null) => (
    <CategoryForm
      category={category}
      nextSortOrder={nextSortOrder}
      pending={save.isPending}
      error={save.isError ? catalogErrorMessage(save.error) : null}
      onCancel={close}
      onSubmit={(draft) => {
        setNotice(null)
        save.mutate(
          { draft, stored: category },
          {
            onSuccess: close,
            onError: (error) => {
              if (!isCatalogOutOfDate(error)) return
              // The form was filled in on a version that is gone: say so and start over.
              setNotice(catalogErrorMessage(error))
              close()
            },
          },
        )
      }}
    />
  )

  return (
    <div className={shared.page}>
      <BackLink to="/admin" label={t('admin.title')} toTheSections />
      <div className={shared.head}>
        <h1>{t('admin.categories.title')}</h1>
        {open !== 'new' && (
          <button
            type="button"
            className={shared.primary}
            onClick={() => {
              save.reset()
              setAsking(null)
              setOpen('new')
            }}
          >
            {t('admin.categories.create')}
          </button>
        )}
      </div>
      <p className={shared.lead}>{t('admin.categories.lead')}</p>

      {notice && (
        <p className={shared.error} role="alert">
          {t(notice)}
        </p>
      )}
      {open === 'new' && <div className={shared.card}>{form(null)}</div>}

      {categories.isPending && <Skeleton className={shared.loading} />}
      {categories.isError && !list && <ErrorState onRetry={() => void categories.refetch()} />}
      {list?.length === 0 && open !== 'new' && <EmptyState title={t('admin.categories.empty')} />}
      {list && list.length > 0 && (
        <ul className={shared.list}>
          {list.map((category) => (
            <li
              key={category.id}
              className={shared.card}
              aria-labelledby={`category-${category.id}-${open === category.id ? 'title' : 'name'}`}
              data-muted={!category.active}
            >
              {open === category.id ? (
                form(category)
              ) : (
                <>
                  <div className={shared.cardHead}>
                    <div className={shared.who}>
                      <b id={`category-${category.id}-name`}>{localizedName(category, lang)}</b>
                      <span>
                        {t('admin.categories.facts', {
                          sortOrder: category.sortOrder,
                          count: category.productCount,
                        })}
                      </span>
                    </div>
                    {!category.active && (
                      <span className={styles.archived}>{t('admin.categories.hidden')}</span>
                    )}
                  </div>
                  {asking === category.id ? (
                    <div
                      className={styles.confirm}
                      role="group"
                      aria-labelledby={`category-${category.id}-ask`}
                    >
                      <p id={`category-${category.id}-ask`}>
                        {t('admin.categories.deleteAsk', { name: localizedName(category, lang) })}
                      </p>
                      <div className={shared.actions}>
                        <button
                          type="button"
                          className={`${shared.secondary} ${styles.danger}`}
                          disabled={remove.isPending}
                          onClick={() =>
                            remove.mutate(category, {
                              onError: (error) => setNotice(catalogErrorMessage(error)),
                              onSettled: () => setAsking(null),
                            })
                          }
                        >
                          {t('admin.catalog.deleteYes')}
                        </button>
                        <button
                          type="button"
                          className={shared.secondary}
                          onClick={() => setAsking(null)}
                        >
                          {t('admin.cancel')}
                        </button>
                      </div>
                    </div>
                  ) : (
                    <div className={shared.actions}>
                      {category.productCount > 0 && (
                        <Link
                          to={`/admin/products?category=${category.id}`}
                          className={shared.link}
                        >
                          {t('admin.categories.showProducts')}
                        </Link>
                      )}
                      <button
                        type="button"
                        className={shared.secondary}
                        onClick={() => {
                          save.reset()
                          setNotice(null)
                          setAsking(null)
                          setOpen(category.id)
                        }}
                      >
                        {t('admin.edit')}
                      </button>
                      {/* A category with products can only be hidden; the form does that. */}
                      {category.productCount === 0 && (
                        <button
                          type="button"
                          className={`${shared.secondary} ${styles.danger}`}
                          onClick={() => {
                            setNotice(null)
                            setOpen(null)
                            setAsking(category.id)
                          }}
                        >
                          {t('admin.categories.delete')}
                        </button>
                      )}
                    </div>
                  )}
                </>
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
