import { Link } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { EmptyState } from '@/shared/ui/states'

export function NotFoundPage() {
  const { t } = useI18n()
  return (
    <div className="page">
      <EmptyState
        title={t('state.notFound')}
        action={<Link to="/catalog">{t('nav.catalog')}</Link>}
      />
    </div>
  )
}
