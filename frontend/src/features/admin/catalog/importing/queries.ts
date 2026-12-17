import { useMutation } from '@tanstack/react-query'
import type { Session } from '@/features/auth/model'
import { ApiError } from '@/shared/api/http'
import { useRefreshCatalog } from '../queries'
import { applyImport, reviewImport } from './api'
import type { ImportFileKind } from './model'

/** The API reads two files at a time; told to come back, the file is sent again. */
const whenImportsAreBusy = (failures: number, error: unknown) =>
  failures < 2 && error instanceof ApiError && error.code === 'IMPORT_BUSY'

/** Reviews a file. Its answer is not kept anywhere but in the mutation: a review is of the moment. */
export function useReviewImport(session: Session) {
  return useMutation({
    mutationFn: ({ kind, contentBase64 }: { kind: ImportFileKind; contentBase64: string }) =>
      reviewImport(kind, contentBase64, session),
    retry: whenImportsAreBusy,
  })
}

/** Saves a review. Whatever the answer, the catalog is read again: a refusal means it changed. */
export function useApplyImport(session: Session) {
  const refresh = useRefreshCatalog()
  return useMutation({
    mutationFn: (previewToken: string) => applyImport(previewToken, session),
    onSettled: refresh,
  })
}
