import type { FormEvent } from 'react'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import shared from '../../Workspace.module.css'
import type { CategoryDraft, ManagedCategory } from '../model'

interface CategoryFormProps {
  /** The category being edited; null for a new one. */
  category: ManagedCategory | null
  /** Where a new category is put unless the administrator says otherwise. */
  nextSortOrder: number
  pending: boolean
  error: MessageKey | null
  onSubmit: (draft: CategoryDraft) => void
  onCancel: () => void
}

const NAMES = [
  ['nameUz', 'uz'],
  ['nameUzc', 'uzc'],
  ['nameRu', 'ru'],
  ['nameEn', 'en'],
] as const

/** A category's names, its place among the others and whether the shop shows it. */
export function CategoryForm({
  category,
  nextSortOrder,
  pending,
  error,
  onSubmit,
  onCancel,
}: CategoryFormProps) {
  const { t } = useI18n()
  const id = category ? `category-${category.id}` : 'category-new'
  // A record older than the rule may lack its Uzbek name; the API says when it becomes needed.
  const needsUzbekName = !category || category.nameUz.trim() !== ''

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const typed = (name: string) => {
      const value = data.get(name)
      return typeof value === 'string' ? value : ''
    }
    onSubmit({
      nameRu: typed('nameRu'),
      nameUz: typed('nameUz'),
      nameUzc: typed('nameUzc'),
      nameEn: typed('nameEn'),
      sortOrder: Number(typed('sortOrder')),
      active: data.get('active') === 'on',
    })
  }

  return (
    <form className={shared.form} onSubmit={submit} aria-labelledby={`${id}-title`}>
      <h2 id={`${id}-title`}>
        {t(category ? 'admin.categories.editTitle' : 'admin.categories.new')}
      </h2>
      <p className={shared.hint}>{t('admin.catalog.namesHint')}</p>
      <div className={shared.fields}>
        {NAMES.map(([name, language]) => (
          <div key={name} className={shared.field}>
            <label htmlFor={`${id}-${name}`}>{t(`admin.catalog.name.${language}`)}</label>
            <input
              id={`${id}-${name}`}
              name={name}
              maxLength={200}
              defaultValue={category?.[name] ?? ''}
              required={name === 'nameUz' && needsUzbekName}
              autoComplete="off"
            />
          </div>
        ))}
        <div className={shared.field}>
          <label htmlFor={`${id}-sortOrder`}>{t('admin.categories.sortOrder')}</label>
          <input
            id={`${id}-sortOrder`}
            name="sortOrder"
            type="number"
            inputMode="numeric"
            min={0}
            max={2147483647}
            step={1}
            defaultValue={category?.sortOrder ?? nextSortOrder}
            required
            aria-describedby={`${id}-sortOrder-hint`}
          />
          <p id={`${id}-sortOrder-hint`} className={shared.hint}>
            {t('admin.categories.sortHint')}
          </p>
        </div>
      </div>
      <div className={shared.field}>
        <label className={shared.check}>
          <input type="checkbox" name="active" defaultChecked={category?.active ?? true} />
          <span>{t('admin.categories.active')}</span>
        </label>
        <p className={shared.hint}>{t('admin.categories.activeHint')}</p>
      </div>

      {error && (
        <p className={shared.error} role="alert">
          {t(error)}
        </p>
      )}
      <div className={shared.actions}>
        <button type="submit" className={shared.primary} disabled={pending}>
          {pending ? t('auth.submitting') : t('admin.save')}
        </button>
        <button type="button" className={shared.secondary} onClick={onCancel}>
          {t('admin.cancel')}
        </button>
      </div>
    </form>
  )
}
