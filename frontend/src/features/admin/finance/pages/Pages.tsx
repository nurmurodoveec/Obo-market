import { useI18n } from '@/shared/i18n/I18nProvider'
import shared from '../../Workspace.module.css'

/** Steps through the pages of a list; not shown for a list that fits on one. */
export function Pages({
  page,
  totalPages,
  label,
  onShow,
}: {
  page: number
  totalPages: number
  /** Says which list these are the pages of, where a screen has more than one. */
  label?: string
  onShow: (page: number) => void
}) {
  const { t } = useI18n()
  if (totalPages <= 1) return null
  return (
    <nav className={shared.pagination} aria-label={label ?? t('catalog.pagination')}>
      <button type="button" disabled={page <= 1} onClick={() => onShow(page - 1)}>
        {t('catalog.previous')}
      </button>
      <span>
        {page} / {totalPages}
      </span>
      <button type="button" disabled={page >= totalPages} onClick={() => onShow(page + 1)}>
        {t('catalog.next')}
      </button>
    </nav>
  )
}
