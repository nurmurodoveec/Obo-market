import { z } from 'zod'

/** Contract: api/openapi/identity.yaml. */
export const userSchema = z.object({
  id: z.uuid(),
  role: z.enum(['CUSTOMER', 'EMPLOYEE', 'ADMIN']),
  login: z.string().nullable(),
  phone: z.string().nullable(),
  enabled: z.boolean(),
  mustChangePassword: z.boolean(),
  employeeId: z.uuid().nullable(),
  customerId: z.uuid().nullable(),
  displayName: z.string().min(1),
  wholesaleApproved: z.boolean(),
})
export type User = z.infer<typeof userSchema>

const tokenSchema = z.string().regex(/^[A-Za-z0-9_-]{43}$/)

export const sessionSchema = z.object({
  user: userSchema,
  /** Sent back in the X-CSRF-Token header with every change the browser requests. */
  csrfToken: tokenSchema,
  expiresAt: z.iso.datetime(),
})
export type Session = z.infer<typeof sessionSchema>

export const profileSchema = z.object({ user: userSchema })
export const registrationContextSchema = z.object({ csrfToken: tokenSchema })
export const signedOutSchema = z.object({ ok: z.literal(true) })
