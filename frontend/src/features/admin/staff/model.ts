import { z } from 'zod'
import { PERMISSIONS, type Permission } from '../model'

/** Contract: api/openapi/identity.yaml (the staff endpoints). */
const version = z.number().int().positive()
const pagination = z.object({
  page: z.number().int().positive(),
  limit: z.number().int().positive(),
  total: z.number().int().nonnegative(),
  totalPages: z.number().int().nonnegative(),
})

export const roleSchema = z.object({
  id: z.uuid(),
  name: z.string().min(1),
  /** An inactive role grants nothing and cannot be newly given. */
  active: z.boolean(),
  /** Grows with every change; a change must name the version it was decided on. */
  version,
  permissions: z.array(z.enum(PERMISSIONS)),
})
export type Role = z.infer<typeof roleSchema>
export const roleListSchema = z.object({ items: z.array(roleSchema) })
export const roleResultSchema = z.object({ item: roleSchema })

export const employeeSchema = z.object({
  id: z.uuid(),
  userId: z.uuid(),
  displayName: z.string().min(1),
  login: z.string().min(1),
  enabled: z.boolean(),
  mustChangePassword: z.boolean(),
  version,
  roles: z.array(z.object({ id: z.uuid(), name: z.string(), active: z.boolean() })),
})
export type Employee = z.infer<typeof employeeSchema>
export const employeePageSchema = z.object({ items: z.array(employeeSchema), pagination })
export type EmployeePage = z.infer<typeof employeePageSchema>
export const employeeResultSchema = z.object({ item: employeeSchema })

/** An employee with the temporary password just set for them. The API returns it this once. */
export const employeeWithPasswordSchema = z.object({
  item: employeeSchema,
  temporaryPassword: z.string().regex(/^[A-Za-z0-9_-]{43}$/),
})
export type EmployeeWithPassword = z.infer<typeof employeeWithPasswordSchema>

const recordedState = z.record(z.string(), z.unknown()).nullable()

/** One line of the record of changes about an employee or a role. */
export const accessChangeSchema = z.object({
  id: z.uuid(),
  actorId: z.uuid().nullable(),
  action: z.string(),
  entityType: z.enum(['Employee', 'EmployeeRole']),
  entityId: z.string(),
  reason: z.string().nullable(),
  /** The state before the change as it was stored; null for something new. */
  before: recordedState,
  after: recordedState,
  createdAt: z.iso.datetime(),
})
export type AccessChange = z.infer<typeof accessChangeSchema>
export const accessChangePageSchema = z.object({ items: z.array(accessChangeSchema), pagination })
export type AccessChangePage = z.infer<typeof accessChangePageSchema>

/** The permissions in the groups the role form shows them in. Every permission is in one group. */
export const PERMISSION_GROUPS: ReadonlyArray<{
  key: 'catalog' | 'orders' | 'inventory'
  permissions: readonly Permission[]
}> = [
  { key: 'catalog', permissions: ['catalog.read', 'catalog.write', 'prices.read'] },
  {
    key: 'orders',
    permissions: [
      'orders.read.own',
      'orders.read.all',
      'orders.create',
      'orders.update',
      'orders.pick',
      'orders.issue',
      'customers.lookup',
    ],
  },
  {
    key: 'inventory',
    permissions: [
      'inventory.read',
      'inventory.receive',
      'inventory.writeoff',
      'inventory.adjust',
      'inventory.transfer',
      'locations.manage',
    ],
  },
]

/** What the administrator writes with every change to who may do what. */
export interface Review {
  reason: string
}

export const STAFF_PAGE_SIZE = 24
