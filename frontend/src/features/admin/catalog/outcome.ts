/**
 * What the product form did before it sent the administrator back to the list, so the list can
 * say it. It travels in the navigation state, never in the address: the browser keeps it with
 * that one history entry (a reload shows it again), and the next navigation leaves it behind.
 */
export interface Outcome {
  kind: 'saved' | 'deleted' | 'gone'
  /** The product's name; empty when it is not known. */
  name: string
}

/** Where the list was when the form was opened, so "back" returns to the same filter. */
export function readFrom(state: unknown): string {
  const from = isRecord(state) ? state.from : undefined
  return typeof from === 'string' && from.startsWith('?') ? from : ''
}

export function readOutcome(state: unknown): Outcome | null {
  const outcome = isRecord(state) ? state.outcome : undefined
  if (!isRecord(outcome)) return null
  const { kind, name } = outcome
  if (kind !== 'saved' && kind !== 'deleted' && kind !== 'gone') return null
  return { kind, name: typeof name === 'string' ? name : '' }
}

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null
