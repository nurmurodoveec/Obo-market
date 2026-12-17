import { useId, useState, type ChangeEvent } from 'react'
import { localizedName } from '@/features/catalog/pack'
import type { Session } from '@/features/auth/model'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { catalogErrorMessage, isCatalogOutOfDate } from '../../errors'
import shared from '../../Workspace.module.css'
import styles from '../Catalog.module.css'
import { MAX_PICTURE_BYTES, PICTURE_TYPES, pictureExtension, type ManagedProduct } from '../model'
import { useUploadProductImage } from '../queries'

interface ProductImageProps {
  product: ManagedProduct
  session: Session
  /** The product as it is after the upload: with the new picture and its next version. */
  onUploaded: (product: ManagedProduct) => void
  /** The product had changed or gone; the page decides what to do about it. */
  onOutOfDate: (error: unknown) => void
}

/** A file's content in base64, read without holding up the page. */
function readBase64(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onerror = () => reject(reader.error ?? new Error('The file could not be read'))
    reader.onload = () => {
      // "data:<type>;base64,<content>"
      const content = typeof reader.result === 'string' ? reader.result.split(',')[1] : undefined
      if (content) resolve(content)
      else reject(new Error('The file is empty'))
    }
    reader.readAsDataURL(file)
  })
}

/** A stored product's picture: the one it has, and choosing a new one. */
export function ProductImage({ product, session, onUploaded, onOutOfDate }: ProductImageProps) {
  const { t, lang } = useI18n()
  const id = useId()
  const upload = useUploadProductImage(session)
  /** Why the chosen file was not sent, or why sending it failed. */
  const [problem, setProblem] = useState<MessageKey | null>(null)
  const [done, setDone] = useState(false)
  const [reading, setReading] = useState(false)
  const busy = reading || upload.isPending

  const choose = async (event: ChangeEvent<HTMLInputElement>) => {
    const input = event.currentTarget
    const file = input.files?.[0]
    // The same file may be chosen again after a refusal.
    input.value = ''
    if (!file) return
    setDone(false)
    setProblem(null)
    const extension = pictureExtension(file.name)
    if (!extension) return setProblem('admin.product.image.problem.type')
    if (file.size === 0 || file.size > MAX_PICTURE_BYTES) {
      return setProblem('admin.product.image.problem.size')
    }
    let contentBase64: string
    setReading(true)
    try {
      contentBase64 = await readBase64(file)
    } catch {
      return setProblem('admin.product.image.problem.unreadable')
    } finally {
      setReading(false)
    }
    upload.mutate(
      { product, extension, contentBase64 },
      {
        onSuccess: (uploaded) => {
          setDone(true)
          onUploaded(uploaded)
        },
        onError: (error) => {
          if (isCatalogOutOfDate(error)) onOutOfDate(error)
          else setProblem(catalogErrorMessage(error))
        },
      },
    )
  }

  return (
    <section className={shared.card} aria-labelledby={`${id}-title`}>
      <h2 id={`${id}-title`}>{t('admin.product.image.title')}</h2>
      {product.imageUrl ? (
        <img
          className={styles.picture}
          src={product.imageUrl}
          alt={t('admin.product.image.alt', { name: localizedName(product, lang) })}
        />
      ) : (
        <p className={shared.hint}>{t('admin.product.image.none')}</p>
      )}
      <p className={shared.hint} id={`${id}-hint`}>
        {t('admin.product.image.hint')}
      </p>
      {problem && (
        <p className={shared.error} role="alert">
          {t(problem)}
        </p>
      )}
      {done && !problem && (
        <p className={styles.status} role="status">
          {t('admin.product.image.done')}
        </p>
      )}
      <div className={shared.actions}>
        <label className={`${shared.secondary} ${styles.fileButton}`} data-busy={busy}>
          <input
            type="file"
            className="visually-hidden"
            accept={PICTURE_TYPES}
            disabled={busy}
            aria-describedby={`${id}-hint`}
            onChange={(event) => void choose(event)}
          />
          {busy
            ? t('admin.product.image.uploading')
            : t(product.imageUrl ? 'admin.product.image.replace' : 'admin.product.image.choose')}
        </label>
      </div>
    </section>
  )
}
