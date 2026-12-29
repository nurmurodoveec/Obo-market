import type { SVGProps } from 'react'

const base: SVGProps<SVGSVGElement> = {
  width: 24,
  height: 24,
  viewBox: '0 0 24 24',
  fill: 'none',
  stroke: 'currentColor',
  strokeWidth: 1.8,
  strokeLinecap: 'round',
  strokeLinejoin: 'round',
  'aria-hidden': true,
}

/** The sections of the workspace, one drawing each; the name is said by the text beside it. */
export const SECTION_ICONS = {
  home: (
    <svg {...base}>
      <path d="M4 10.5 12 4l8 6.5V19a1 1 0 0 1-1 1h-4.5v-5.5h-5V20H5a1 1 0 0 1-1-1z" />
    </svg>
  ),
  orders: (
    <svg {...base}>
      <path d="M7 4h10a1 1 0 0 1 1 1v15l-3-1.8-3 1.8-3-1.8L6 20V5a1 1 0 0 1 1-1z" />
      <path d="M9.5 9h5M9.5 12.5h5" />
    </svg>
  ),
  finance: (
    <svg {...base}>
      <rect x="3.5" y="6" width="17" height="12" rx="2" />
      <circle cx="12" cy="12" r="2.6" />
      <path d="M6.8 9.5v5M17.2 9.5v5" />
    </svg>
  ),
  products: (
    <svg {...base}>
      <path d="M12 3 4 7v10l8 4 8-4V7z" />
      <path d="M4 7l8 4 8-4M12 11v10" />
    </svg>
  ),
  categories: (
    <svg {...base}>
      <path d="M3.5 7a2 2 0 0 1 2-2h3.6l2 2.2h7.4a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z" />
    </svg>
  ),
  accounts: (
    <svg {...base}>
      <circle cx="12" cy="8.2" r="3.7" />
      <path d="M4.8 20c.9-3.6 3.8-5.4 7.2-5.4s6.3 1.8 7.2 5.4" />
    </svg>
  ),
  employees: (
    <svg {...base}>
      <circle cx="9" cy="8.5" r="3.2" />
      <path d="M2.8 19.5c.7-3.2 3.2-4.8 6.2-4.8s5.5 1.6 6.2 4.8" />
      <path d="M15.5 5.6a3.2 3.2 0 0 1 0 5.8M17.8 14.9c1.8.6 3 2.1 3.4 4.6" />
    </svg>
  ),
  roles: (
    <svg {...base}>
      <path d="M12 3.5 5 6v5.5c0 4.3 2.9 7.4 7 9 4.1-1.6 7-4.7 7-9V6z" />
      <path d="m9.2 12 2 2 3.6-3.8" />
    </svg>
  ),
  shop: (
    <svg {...base}>
      <path d="M4 9.5 5.5 4h13L20 9.5M4 9.5h16M4 9.5V19a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1V9.5" />
      <path d="M9.5 20v-5.5h5V20" />
    </svg>
  ),
} as const

export type SectionIcon = keyof typeof SECTION_ICONS

/** Points to where a row leads. */
export function Chevron() {
  return (
    <svg {...base} width={16} height={16} strokeWidth={2.4}>
      <path d="m9 5 7 7-7 7" />
    </svg>
  )
}

/** Points back to where a page was opened from. */
export function BackChevron() {
  return (
    <svg {...base} width={20} height={20} strokeWidth={2.4}>
      <path d="m15 5-7 7 7 7" />
    </svg>
  )
}
