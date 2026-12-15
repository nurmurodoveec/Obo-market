import { useOutletContext } from 'react-router-dom'
import type { Session } from '@/features/auth/model'

/** What every page of the staff workspace is given by its layout: a staff session that is live. */
export interface Workspace {
  session: Session
}

export function useWorkspace(): Workspace {
  return useOutletContext<Workspace>()
}
