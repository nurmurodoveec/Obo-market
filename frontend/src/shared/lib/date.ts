const TASHKENT = new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
  timeZone: 'Asia/Tashkent',
})

/**
 * A moment as the shop's clock shows it: `15.12.2026, 19:06`, Tashkent time. Written with digits
 * only, because browsers do not ship month names for every language the shop speaks.
 */
export function formatDateTime(iso: string): string {
  const parts = Object.fromEntries(
    TASHKENT.formatToParts(new Date(iso)).map(({ type, value }) => [type, value]),
  )
  return `${parts.day}.${parts.month}.${parts.year}, ${parts.hour}:${parts.minute}`
}

/** The time of day of a moment, as the shop's clock shows it: `19:06`, Tashkent time. */
export function formatTime(iso: string): string {
  const parts = Object.fromEntries(
    TASHKENT.formatToParts(new Date(iso)).map(({ type, value }) => [type, value]),
  )
  return `${parts.hour}:${parts.minute}`
}
