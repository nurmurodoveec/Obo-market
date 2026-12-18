/**
 * A table's own entry for a key. Reading `table[key]` with a key that came from outside also
 * finds what every object inherits (`toString`, `constructor`), which is never an entry.
 */
export function own<T>(table: Readonly<Record<string, T>>, key: string): T | undefined {
  return Object.hasOwn(table, key) ? table[key] : undefined
}
