import { describe, expect, it } from 'vitest'
import { customerProfileResultSchema } from './model'

const profile = {
  customerId: '3d8c88ec-d781-46d5-9f2b-bf171ea1a14e',
  userId: '5c000000-0000-4000-8000-000000000001',
  displayName: 'Aziz Karimov',
  phone: '+998901234567',
  version: 3,
}

describe('customerProfileResultSchema', () => {
  it('accepts a profile as the API gives it', () => {
    expect(customerProfileResultSchema.parse({ item: profile }).item).toEqual(profile)
  })

  it('rejects a number that is not in its stored form, a name of nothing, a version of none', () => {
    for (const patch of [
      { phone: '901234567' },
      { phone: '+998 90 123 45 67' },
      { phone: null },
      { displayName: '' },
      { version: 0 },
      { version: '3' },
      { customerId: 'aziz' },
      { userId: undefined },
    ]) {
      const answer = { item: { ...profile, ...patch } }
      expect(customerProfileResultSchema.safeParse(answer).success, JSON.stringify(patch)).toBe(
        false,
      )
    }
  })
})
