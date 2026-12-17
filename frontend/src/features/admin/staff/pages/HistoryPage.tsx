import { Navigate, useLocation, useParams, useSearchParams } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { formatDateTime } from '@/shared/lib/date'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { BackLink } from '../../ui/BackLink'
import { useWorkspace } from '../../workspace'
import { actionLabel, factsOf, signedOut, type ChangeFact } from '../history'
import { useHistory } from '../queries'
import styles from '../../Workspace.module.css'

const ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

/** The lists a history is opened from; each says which one it is in the link's state. */
const SOURCES = ['employees', 'roles'] as const
type Source = (typeof SOURCES)[number]

function sourceOf(state: unknown): Source | null {
  return SOURCES.find((source) => source === state) ?? null
}

/** The record of changes to one employee or one role, newest first. */
export function HistoryPage() {
  const { t } = useI18n()
  const { session } = useWorkspace()
  const { id = '' } = useParams()
  const [params, setParams] = useSearchParams()
  // Opened by its address alone, a history does not know its list: the way back is the sections.
  const source = sourceOf(useLocation().state)
  const page = Math.max(1, Math.trunc(Number(params.get('page'))) || 1)
  const allowed = session.user.role === 'ADMIN' && ID.test(id)
  const history = useHistory(id, page, allowed)

  if (!allowed) return <Navigate to="/admin" replace />

  /** One side of a fact, in words. */
  const say = (fact: ChangeFact, value: ChangeFact['before']) => {
    if (value === null) return t('admin.history.nothing')
    if (fact.field === 'active') return t(value ? 'admin.roles.active' : 'admin.roles.inactive')
    if (fact.field === 'enabled') {
      return t(value ? 'admin.history.enabled.true' : 'admin.history.enabled.false')
    }
    if (Array.isArray(value)) {
      return value.length === 0
        ? t('admin.history.nothing')
        : value.map((permission) => t(`admin.permission.${permission}`)).join(', ')
    }
    return String(value)
  }

  const list = history.data
  return (
    <div className={styles.page}>
      <BackLink
        to={source ? `/admin/${source}` : '/admin'}
        label={t(source ? `admin.nav.${source}` : 'admin.title')}
      />
      <div className={styles.head}>
        <h1>{t('admin.history.title')}</h1>
      </div>
      {history.isPending && <Skeleton className={styles.loading} />}
      {history.isError && !list && <ErrorState onRetry={() => void history.refetch()} />}
      {list?.items.length === 0 && <EmptyState title={t('admin.history.empty')} />}
      {list && list.items.length > 0 && (
        <ol className={styles.list}>
          {list.items.map((change) => {
            const label = actionLabel(change.action)
            return (
              <li key={change.id} className={styles.card}>
                <div className={styles.cardHead}>
                  <h2>{label ? t(label) : change.action}</h2>
                  <time className={styles.when} dateTime={change.createdAt}>
                    {formatDateTime(change.createdAt)}
                  </time>
                </div>
                <dl className={styles.facts}>
                  {factsOf(change).map((fact) => (
                    <div key={fact.field}>
                      <dt>{t(`admin.history.field.${fact.field}`)}</dt>
                      <dd>
                        {fact.before !== null && (
                          <>
                            <s>{say(fact, fact.before)}</s>{' '}
                          </>
                        )}
                        {say(fact, fact.after)}
                      </dd>
                    </div>
                  ))}
                </dl>
                {signedOut(change) && change.entityType === 'Employee' && (
                  <p className={styles.reason}>{t('admin.history.sessionsRevoked')}</p>
                )}
                {change.reason && (
                  <p className={styles.reason}>
                    {t('admin.history.reason')}: {change.reason}
                  </p>
                )}
              </li>
            )
          })}
        </ol>
      )}
      {list && list.pagination.totalPages > 1 && (
        <nav className={styles.pagination} aria-label={t('catalog.pagination')}>
          <button
            type="button"
            disabled={page <= 1}
            onClick={() => setParams(page > 2 ? { page: String(page - 1) } : {}, { state: source })}
          >
            {t('catalog.previous')}
          </button>
          <span>
            {page} / {list.pagination.totalPages}
          </span>
          <button
            type="button"
            disabled={page >= list.pagination.totalPages}
            onClick={() => setParams({ page: String(page + 1) }, { state: source })}
          >
            {t('catalog.next')}
          </button>
        </nav>
      )}
    </div>
  )
}
