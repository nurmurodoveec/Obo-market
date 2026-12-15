import { z } from 'zod'
import { userSchema } from '@/features/auth/model'

/** Contract: api/openapi/identity.yaml. */
export const PERMISSIONS = [
  'catalog.read',
  'catalog.write',
  'orders.read.own',
  'orders.read.all',
  'orders.create',
  'orders.update',
  'orders.pick',
  'orders.issue',
  'inventory.read',
  'inventory.receive',
  'inventory.writeoff',
  'inventory.adjust',
  'inventory.transfer',
  'locations.manage',
  'customers.lookup',
  'prices.read',
] as const
export type Permission = (typeof PERMISSIONS)[number]

/** What the signed-in member of staff may do right now. */
export const staffAccessSchema = z.object({
  headAdministrator: z.boolean(),
  employeeId: z.uuid().nullable(),
  permissions: z.array(z.enum(PERMISSIONS)),
})
export type StaffAccess = z.infer<typeof staffAccessSchema>

/** A customer's or an employee's account, as the administrator sees it. */
export type Account = z.infer<typeof userSchema>

const paginationSchema = z.object({
  page: z.number().int().positive(),
  limit: z.number().int().positive(),
  total: z.number().int().nonnegative(),
  totalPages: z.number().int().nonnegative(),
})

export const accountPageSchema = z.object({
  items: z.array(userSchema),
  pagination: paginationSchema,
})
export type AccountPage = z.infer<typeof accountPageSchema>

export const accountResultSchema = z.object({ account: userSchema })

/** An account with the temporary password just set for it. The API returns it this once. */
export const temporaryAccessSchema = z.object({
  account: userSchema,
  temporaryPassword: z.string().regex(/^[A-Za-z0-9_-]{43}$/),
})
export type TemporaryAccess = z.infer<typeof temporaryAccessSchema>

export const ACCOUNT_ROLES = ['CUSTOMER', 'EMPLOYEE'] as const
export type AccountRole = (typeof ACCOUNT_ROLES)[number]
export const CUSTOMER_TYPES = ['RETAIL', 'PERMANENT', 'DEBT'] as const
export type CustomerType = (typeof CUSTOMER_TYPES)[number]
export const ACCOUNT_SORTS = ['NEWEST', 'NAME'] as const
export type AccountSort = (typeof ACCOUNT_SORTS)[number]

/**
 * Which accounts to list. The API refuses a customer type without `role: 'CUSTOMER'` and sorting
 * by name without a role, so {@link normalizeFilter} drops what cannot be asked.
 */
export interface AccountFilter {
  role: AccountRole | null
  customerType: CustomerType | null
  sort: AccountSort
  query: string
  page: number
}

export const PAGE_SIZE = 24

export function normalizeFilter(filter: AccountFilter): AccountFilter {
  return {
    ...filter,
    customerType: filter.role === 'CUSTOMER' ? filter.customerType : null,
    sort: filter.role ? filter.sort : 'NEWEST',
    query: filter.query.trim().slice(0, 100),
    page: Math.max(1, Math.trunc(filter.page) || 1),
  }
}

/** A new account: an employee signs in with a login, a customer with a phone number. */
export type NewAccount =
  | { role: 'EMPLOYEE'; displayName: string; login: string }
  | { role: 'CUSTOMER'; displayName: string; phone: string }
