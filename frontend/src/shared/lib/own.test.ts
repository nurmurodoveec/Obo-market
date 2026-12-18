import { describe, expect, it } from 'vitest'
import { own } from './own'

describe('own', () => {
  const table = { BOX: 'quti', EMPTY: '' }

  it('gives the entry a table has for a key, even an empty one', () => {
    expect(own(table, 'BOX')).toBe('quti')
    expect(own(table, 'EMPTY')).toBe('')
  })

  it('gives nothing for a key the table lacks, inherited names included', () => {
    expect(own(table, 'BLOCK')).toBeUndefined()
    expect(own(table, 'toString')).toBeUndefined()
    expect(own(table, 'constructor')).toBeUndefined()
    expect(own(table, '__proto__')).toBeUndefined()
  })
})
