import { Link, type To } from 'react-router-dom'
import styles from './BackLink.module.css'
import { BackChevron } from './icons'

interface BackLinkProps {
  to: To
  /** Where it leads, by name: "Products", not "Back". */
  label: string
  /** Carried to the page it leads to, for a list to open as it was left. */
  state?: unknown
  /**
   * For the first page of a section, whose way back is the list of sections: a wide screen keeps
   * that list beside the page and needs no link to it.
   */
  toTheSections?: boolean
}

/** The way back from a page, at its top left, named after where it leads. */
export function BackLink({ to, label, state, toTheSections = false }: BackLinkProps) {
  return (
    <Link to={to} state={state} className={styles.back} data-sections={toTheSections}>
      <BackChevron />
      <span>{label}</span>
    </Link>
  )
}
