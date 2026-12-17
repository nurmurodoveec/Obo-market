import { useState, type ChangeEvent } from 'react'
import { Link, Navigate, useLocation } from 'react-router-dom'
import { localizedName } from '@/features/catalog/pack'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { formatTime } from '@/shared/lib/date'
import { readBase64 } from '@/shared/lib/file'
import { importErrorMessage, isImportReviewSpent } from '../../errors'
import { BackLink } from '../../ui/BackLink'
import { Badge } from '../../ui/DisclosureRow'
import shared from '../../Workspace.module.css'
import { useWorkspace } from '../../workspace'
import catalog from '../Catalog.module.css'
import { IMPORT_TEMPLATE_URL } from '../importing/api'
import {
  columnOf,
  IMPORT_FILE_TYPES,
  importFileKind,
  MAX_IMPORT_BYTES,
  problemMessage,
  problemsToSay,
  type ImportFileKind,
  type ReviewedRow,
} from '../importing/model'
import { useApplyImport, useReviewImport } from '../importing/queries'
import { readFrom } from '../outcome'
import styles from './ProductImportPage.module.css'

/** How many rows of a review are shown at first, and how many more each time more are asked for. */
const ROWS_AT_A_TIME = 50

/**
 * Many products from one file, in two steps on purpose: the file is reviewed row by row, and only
 * what was shown is then saved. Nothing of the file is kept between the two but in this page.
 */
export function ProductImportPage() {
  const { t, lang } = useI18n()
  const { session } = useWorkspace()
  const back = `/admin/products${readFrom(useLocation().state)}`
  const review = useReviewImport(session)
  const apply = useApplyImport(session)
  /** The file last chosen: it is held so that it can be reviewed again without choosing it anew. */
  const [chosen, setChosen] = useState<{ file: File; kind: ImportFileKind } | null>(null)
  /** Why the chosen file was not sent, or why its review can no longer be saved. */
  const [problem, setProblem] = useState<MessageKey | null>(null)
  /** Whether the last review became useless, so that reviewing the same file again is offered. */
  const [spent, setSpent] = useState(false)
  const [reading, setReading] = useState(false)
  const [shown, setShown] = useState(ROWS_AT_A_TIME)

  if (session.user.role !== 'ADMIN') return <Navigate to="/admin" replace />

  const busy = reading || review.isPending
  const check = async (file: File, kind: ImportFileKind) => {
    setProblem(null)
    setSpent(false)
    setShown(ROWS_AT_A_TIME)
    review.reset()
    apply.reset()
    let contentBase64: string
    setReading(true)
    try {
      contentBase64 = await readBase64(file)
    } catch {
      return setProblem('admin.import.file.problem.unreadable')
    } finally {
      setReading(false)
    }
    review.mutate({ kind, contentBase64 })
  }
  const choose = (event: ChangeEvent<HTMLInputElement>) => {
    const input = event.currentTarget
    const file = input.files?.[0]
    // The same file may be chosen again once it has been corrected.
    input.value = ''
    if (!file) return
    // Whatever was on the page belonged to the file before: its review, and the file itself.
    review.reset()
    setChosen(null)
    const kind = importFileKind(file.name)
    if (!kind) return setProblem('admin.import.file.problem.type')
    if (file.size === 0 || file.size > MAX_IMPORT_BYTES) {
      return setProblem('admin.import.file.problem.size')
    }
    setChosen({ file, kind })
    void check(file, kind)
  }
  const save = (previewToken: string) =>
    apply.mutate(previewToken, {
      onError: (error) => {
        if (!isImportReviewSpent(error)) return
        // The review is of no more use: say why, and offer to review the same file again.
        setProblem(importErrorMessage(error))
        setSpent(true)
        review.reset()
        apply.reset()
      },
    })
  /** From what was saved back to the first step; the file that was saved is let go. */
  const startOver = () => {
    review.reset()
    apply.reset()
    setChosen(null)
  }
  /** The button that opens the device's file picker. */
  const picker = (label: MessageKey, look: string | undefined) => (
    <label className={`${look} ${catalog.fileButton}`} data-busy={busy}>
      <input
        type="file"
        className="visually-hidden"
        accept={IMPORT_FILE_TYPES}
        disabled={busy}
        onChange={choose}
      />
      {busy ? t('admin.import.file.checking') : t(label)}
    </label>
  )
  const head = (
    <>
      <BackLink to={back} label={t('admin.nav.products')} />
      <div className={shared.head}>
        <h1>{t('admin.import.title')}</h1>
      </div>
    </>
  )

  if (apply.isSuccess) {
    return (
      <div className={shared.page}>
        {head}
        <p className={catalog.status} role="status">
          {t('admin.import.done', { created: apply.data.created, updated: apply.data.updated })}
        </p>
        <div className={shared.rows}>
          <Link to={back} className={shared.rowAction}>
            {t('admin.nav.products')}
          </Link>
          <button type="button" className={shared.rowAction} onClick={startOver}>
            {t('admin.import.again')}
          </button>
        </div>
      </div>
    )
  }

  if (review.data) {
    const { summary, rows, previewToken, expiresAt } = review.data
    const refused = summary.errors > 0
    // With anything refused there is nothing to save: what matters is what must be corrected.
    const listed = refused ? rows.filter((row) => row.action === 'ERROR') : rows
    const more = Math.min(ROWS_AT_A_TIME, listed.length - shown)
    return (
      <div className={shared.page}>
        {head}
        <section className={styles.review} aria-labelledby="import-review">
          <h2 id="import-review">{t('admin.import.review.title')}</h2>
          {chosen && (
            <p className={shared.hint}>
              {t('admin.import.review.file', { name: chosen.file.name })}
            </p>
          )}
          <dl className={styles.summary}>
            {(['created', 'updated', 'errors'] as const).map((kind) => (
              <div key={kind} data-bad={kind === 'errors' && refused}>
                <dt>{t(`admin.import.review.${kind}`)}</dt>
                <dd>{summary[kind]}</dd>
              </div>
            ))}
          </dl>
          {refused ? (
            <p className={shared.error}>{t('admin.import.review.refused')}</p>
          ) : (
            expiresAt && (
              <p className={shared.hint}>
                {t('admin.import.review.ready', { time: formatTime(expiresAt) })}
              </p>
            )
          )}
        </section>

        <section className={styles.review} aria-labelledby="import-rows">
          <h2 id="import-rows">
            {t(refused ? 'admin.import.review.toFix' : 'admin.import.review.rows')}
          </h2>
          <ul className={shared.list}>
            {listed.slice(0, shown).map((row) => (
              <li key={row.row} className={styles.row}>
                <div className={styles.where}>
                  <b>{t('admin.import.row', { row: row.row })}</b>
                  <span>{row.sku}</span>
                  {row.action !== 'ERROR' && (
                    <Badge kind={row.action === 'CREATE' ? 'accent' : undefined}>
                      {t(`admin.import.action.${row.action}`)}
                    </Badge>
                  )}
                </div>
                {row.action === 'ERROR' ? (
                  <ul className={styles.problems}>
                    {problemsToSay(row.errors).map((said) => (
                      <li key={`${said.field} ${said.code}`}>
                        {columnOf(said.field) === null ? (
                          t('admin.import.row.whole')
                        ) : (
                          <code>{columnOf(said.field)}</code>
                        )}
                        : {t(problemMessage(said.code))}
                      </li>
                    ))}
                  </ul>
                ) : (
                  <span className={styles.name}>{nameOf(row, lang)}</span>
                )}
              </li>
            ))}
          </ul>
          {more > 0 && (
            <button
              type="button"
              className={shared.secondary}
              onClick={() => setShown((count) => count + ROWS_AT_A_TIME)}
            >
              {t('admin.import.more', { count: more })}
            </button>
          )}
        </section>

        {apply.isError && (
          <p className={shared.error} role="alert">
            {t(importErrorMessage(apply.error))}
          </p>
        )}
        <div className={shared.bar} data-stacked="true">
          {previewToken && (
            <button
              type="button"
              className={shared.primary}
              disabled={apply.isPending}
              onClick={() => save(previewToken)}
            >
              {apply.isPending
                ? t('auth.submitting')
                : t('admin.import.apply', { count: summary.total })}
            </button>
          )}
          {picker('admin.import.file.other', previewToken ? shared.secondary : shared.primary)}
        </div>
      </div>
    )
  }

  const said = problem ?? (review.isError ? importErrorMessage(review.error) : null)
  return (
    <div className={shared.page}>
      {head}
      <p className={shared.lead}>{t('admin.import.lead')}</p>

      <section className={shared.card} aria-labelledby="import-template">
        <h2 id="import-template">{t('admin.import.template.title')}</h2>
        <p className={shared.hint}>{t('admin.import.template.hint')}</p>
        <div className={shared.rows}>
          <a className={shared.rowAction} href={IMPORT_TEMPLATE_URL} download>
            {t('admin.import.template.download')}
          </a>
        </div>
      </section>

      <section className={shared.card} aria-labelledby="import-file">
        <h2 id="import-file">{t('admin.import.file.title')}</h2>
        <p className={shared.hint}>{t('admin.import.file.hint')}</p>
        {said && (
          <p className={shared.error} role="alert">
            {t(said)}
          </p>
        )}
        <div className={shared.actions}>
          {spent && chosen && (
            <button
              type="button"
              className={shared.primary}
              disabled={busy}
              onClick={() => void check(chosen.file, chosen.kind)}
            >
              {busy ? t('admin.import.file.checking') : t('admin.import.recheck')}
            </button>
          )}
          {picker(
            spent && chosen ? 'admin.import.file.other' : 'admin.import.file.choose',
            spent && chosen ? shared.secondary : shared.primary,
          )}
        </div>
      </section>
    </div>
  )
}

/** The name a good row's product will go by, in the reader's language. */
function nameOf(row: ReviewedRow, lang: Parameters<typeof localizedName>[1]): string {
  const names = row.product
  if (!names) return ''
  return localizedName(
    {
      nameUz: names.nameUz ?? '',
      nameRu: names.nameRu ?? '',
      nameUzc: names.nameUzc,
      nameEn: names.nameEn,
    },
    lang,
  )
}
