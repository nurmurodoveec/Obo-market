export type Season = 'newyear' | 'winter' | 'spring' | 'summer' | 'autumn'

/** December is the New Year season; the rest follows the calendar. */
export function seasonOf(date: Date): Season {
  const month = date.getMonth()
  if (month === 11) return 'newyear'
  if (month < 2) return 'winter'
  if (month < 5) return 'spring'
  if (month < 8) return 'summer'
  return 'autumn'
}

/** Two accent lights per season; the brand orange is always the third. */
export const SEASON_LIGHT: Record<Season, readonly [string, string]> = {
  newyear: ['#2B4BFF', '#8A3CFF'],
  winter: ['#2B4BFF', '#8A3CFF'],
  spring: ['#16B86A', '#FF5FA2'],
  summer: ['#12A8E0', '#FFC400'],
  autumn: ['#C2264B', '#B8651A'],
}

export interface Countdown {
  days: number
  hours: number
  minutes: number
  seconds: number
}
export function untilNewYear(now: Date): Countdown {
  const left = Math.max(0, new Date(now.getFullYear() + 1, 0, 1).getTime() - now.getTime())
  return {
    days: Math.floor(left / 86_400_000),
    hours: Math.floor(left / 3_600_000) % 24,
    minutes: Math.floor(left / 60_000) % 60,
    seconds: Math.floor(left / 1000) % 60,
  }
}
