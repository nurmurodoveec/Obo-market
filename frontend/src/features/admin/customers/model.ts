import { z } from 'zod'

/** Contract of a customer's profile (see /api/openapi/identity.yaml, `CustomerProfile`). */
export const customerProfileSchema = z.object({
  /** The profile's id, which orders and personal prices refer to. */
  customerId: z.uuid(),
  /** The account the customer signs in with. */
  userId: z.uuid(),
  displayName: z.string().min(1),
  phone: z.string().regex(/^\+998[0-9]{9}$/),
  /** Sent back with a change. */
  version: z.number().int().positive(),
})
export type CustomerProfile = z.infer<typeof customerProfileSchema>

export const customerProfileResultSchema = z.object({ item: customerProfileSchema })

/** A correction as the administrator filled it in, already read: the phone in its stored form. */
export interface ProfileChange {
  displayName: string
  phone: string
  /** Why, for the record of changes. */
  reason: string
}
