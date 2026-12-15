import type { Session } from '@/features/auth/model'
import { getJson, postJson, sendJson } from '@/shared/api/http'
import type { Permission } from '../model'
import {
  accessChangePageSchema,
  employeePageSchema,
  employeeResultSchema,
  employeeWithPasswordSchema,
  roleListSchema,
  roleResultSchema,
  STAFF_PAGE_SIZE,
  type AccessChangePage,
  type Employee,
  type EmployeePage,
  type EmployeeWithPassword,
  type Review,
  type Role,
} from './model'

const ROLES = '/api/admin/roles'
const EMPLOYEES = '/api/admin/employees'

/** Every change carries the administrator's reason and an explicit confirmation. */
const reviewed = (review: Review) => ({ reason: review.reason.trim(), confirmed: true })
const csrf = (session: Session) => ({ csrfToken: session.csrfToken })

export async function fetchRoles(signal?: AbortSignal): Promise<Role[]> {
  return (await getJson(ROLES, roleListSchema, signal)).items
}

export interface RoleDraft {
  name: string
  permissions: Permission[]
  active: boolean
}

export async function createRole(draft: RoleDraft, review: Review, session: Session) {
  const body = { name: draft.name.trim(), permissions: draft.permissions, ...reviewed(review) }
  return (await postJson(ROLES, body, roleResultSchema, csrf(session))).item
}

export async function updateRole(role: Role, draft: RoleDraft, review: Review, session: Session) {
  const body = {
    name: draft.name.trim(),
    permissions: draft.permissions,
    active: draft.active,
    expectedVersion: role.version,
    ...reviewed(review),
  }
  return (await sendJson('PATCH', `${ROLES}/${role.id}`, body, roleResultSchema, csrf(session)))
    .item
}

export function fetchEmployees(
  query: string,
  page: number,
  signal?: AbortSignal,
): Promise<EmployeePage> {
  const params = new URLSearchParams({ page: String(page), limit: String(STAFF_PAGE_SIZE) })
  if (query) params.set('query', query)
  return getJson(`${EMPLOYEES}?${params}`, employeePageSchema, signal)
}

export function createEmployee(
  employee: { displayName: string; login: string },
  review: Review,
  session: Session,
): Promise<EmployeeWithPassword> {
  const body = {
    displayName: employee.displayName.trim(),
    login: employee.login.trim(),
    ...reviewed(review),
  }
  return postJson(EMPLOYEES, body, employeeWithPasswordSchema, csrf(session))
}

/** What can be done to one employee. Each kind is one endpoint. */
export type EmployeeChange =
  | { kind: 'profile'; displayName: string; login: string }
  | { kind: 'roles'; roleIds: string[] }
  | { kind: 'enabled'; enabled: boolean }
  | { kind: 'reset' }

/**
 * Applies one change to an employee as the screen showed them: the API is told that version and
 * refuses with `RBAC_STALE` when the employee was changed meanwhile.
 */
export async function changeEmployee(
  employee: Employee,
  change: EmployeeChange,
  review: Review,
  session: Session,
): Promise<{ item: Employee; temporaryPassword?: string }> {
  const one = `${EMPLOYEES}/${employee.id}`
  const common = { expectedVersion: employee.version, ...reviewed(review) }
  switch (change.kind) {
    case 'profile':
      return sendJson(
        'PATCH',
        `${one}/profile`,
        { displayName: change.displayName.trim(), login: change.login.trim(), ...common },
        employeeResultSchema,
        csrf(session),
      )
    case 'roles':
      return sendJson(
        'PUT',
        `${one}/roles`,
        { roleIds: change.roleIds, ...common },
        employeeResultSchema,
        csrf(session),
      )
    case 'enabled':
      return sendJson(
        'PATCH',
        `${one}/enabled`,
        { enabled: change.enabled, ...common },
        employeeResultSchema,
        csrf(session),
      )
    case 'reset':
      return postJson(`${one}/reset-password`, common, employeeWithPasswordSchema, csrf(session))
  }
}

export function fetchHistory(
  employeeOrRoleId: string,
  page: number,
  signal?: AbortSignal,
): Promise<AccessChangePage> {
  const params = new URLSearchParams({ page: String(page), limit: String(STAFF_PAGE_SIZE) })
  return getJson(
    `/api/admin/access-history/${encodeURIComponent(employeeOrRoleId)}?${params}`,
    accessChangePageSchema,
    signal,
  )
}
