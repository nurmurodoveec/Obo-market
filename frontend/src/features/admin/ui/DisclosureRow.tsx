import type { ReactNode } from 'react'
import styles from './DisclosureRow.module.css'
import { Chevron } from './icons'

interface DisclosureRowProps {
  /** Unique on the page: the row's parts are named from it. */
  id: string
  name: string
  /** What else the closed row says. It is read out as the row's description. */
  about: ReactNode
  /** Something that is switched off or archived is shown quieter. */
  muted?: boolean
  open: boolean
  onToggle: () => void
  /** What can be done with it: shown only while the row is open. */
  children: ReactNode
}

/**
 * One thing in a list that keeps what can be done with it folded away: the whole row is the
 * button that opens it. A long list stays a list of names, and one tap leads to the actions.
 */
export function DisclosureRow(props: DisclosureRowProps) {
  const { id, open } = props
  return (
    <li className={styles.item} aria-labelledby={`${id}-name`} data-muted={props.muted ?? false}>
      <button
        type="button"
        className={styles.summary}
        aria-expanded={open}
        aria-controls={open ? `${id}-panel` : undefined}
        aria-labelledby={`${id}-name`}
        aria-describedby={`${id}-about`}
        onClick={props.onToggle}
      >
        <span className={styles.text}>
          <b id={`${id}-name`}>{props.name}</b>
          <span id={`${id}-about`} className={styles.about}>
            {props.about}
          </span>
        </span>
        <span className={styles.chevron}>
          <Chevron />
        </span>
      </button>
      {open && (
        <div id={`${id}-panel`} className={styles.panel}>
          {props.children}
        </div>
      )}
    </li>
  )
}

/** A short fact about a row: its kind, or a state worth noticing. */
export function Badge({ kind, children }: { kind?: 'accent' | 'danger'; children: ReactNode }) {
  return (
    <span className={styles.badge} data-kind={kind}>
      {children}
    </span>
  )
}
