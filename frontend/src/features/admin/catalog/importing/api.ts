import type { Session } from '@/features/auth/model'
import { postJson } from '@/shared/api/http'
import {
  importResultSchema,
  importReviewSchema,
  type ImportFileKind,
  type ImportResult,
  type ImportReview,
} from './model'

const IMPORT = '/api/admin/products/import'
const csrf = (session: Session) => ({ csrfToken: session.csrfToken })

/** Where the file to fill in is downloaded from; the browser saves it under the API's name. */
export const IMPORT_TEMPLATE_URL = `${IMPORT}/template`

/**
 * Asks what a file would do. Nothing is saved.
 *
 * @param kind decides how the API reads the content; the file's own name is not sent
 * @param contentBase64 the file, in base64
 */
export function reviewImport(
  kind: ImportFileKind,
  contentBase64: string,
  session: Session,
): Promise<ImportReview> {
  const body = { filename: `import.${kind}`, contentBase64 }
  return postJson(`${IMPORT}/preview`, body, importReviewSchema, csrf(session))
}

/**
 * Saves exactly what a review showed, or nothing. Asking again with the same token answers what
 * was done the first time.
 */
export function applyImport(previewToken: string, session: Session): Promise<ImportResult> {
  return postJson(`${IMPORT}/apply`, { previewToken }, importResultSchema, csrf(session))
}
