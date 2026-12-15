import type { MessageKey } from '@/shared/i18n/messages'
import { PERMISSIONS, type Permission } from '../model'
import type { AccessChange } from './model'

/** One fact of a recorded change, ready to be put into words. */
export type ChangeFact =
  | { field: 'name' | 'displayName' | 'login'; before: string | null; after: string }
  | { field: 'active' | 'enabled'; before: boolean | null; after: boolean }
  | { field: 'roleIds' | 'affectedEmployeeCount'; before: number | null; after: number }
  | { field: 'permissions'; before: Permission[] | null; after: Permission[] }

const text = (value: unknown): string | null => (typeof value === 'string' ? value : null)
const flag = (value: unknown): boolean | null => (typeof value === 'boolean' ? value : null)
const count = (value: unknown): number | null =>
  Array.isArray(value) ? value.length : typeof value === 'number' ? value : null
const permissions = (value: unknown): Permission[] | null =>
  Array.isArray(value)
    ? PERMISSIONS.filter((permission) => (value as unknown[]).includes(permission))
    : null
const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b)

/**
 * What a recorded change says, as facts: only fields this screen knows, and for a change to
 * something that existed only the fields that are different afterwards. The record stores
 * whatever the API wrote at the time, so nothing here trusts its shape.
 */
export function factsOf(change: AccessChange): ChangeFact[] {
  const before = change.before ?? {}
  const after = change.after ?? {}
  const isNew = change.before === null
  const facts: ChangeFact[] = []
  // The record of an update keeps the whole state afterwards but only the changed part of the
  // state before: a field that is not in `before` did not change.
  const changed = (field: string) =>
    field in after && (isNew || (field in before && !same(before[field], after[field])))

  for (const field of ['name', 'displayName', 'login'] as const) {
    const value = text(after[field])
    if (value !== null && changed(field)) {
      facts.push({ field, before: text(before[field]), after: value })
    }
  }
  for (const field of ['active', 'enabled'] as const) {
    const value = flag(after[field])
    // Everything starts active and enabled: saying so about something new says nothing.
    if (value !== null && !isNew && changed(field)) {
      facts.push({ field, before: flag(before[field]), after: value })
    }
  }
  const granted = permissions(after.permissions)
  if (granted !== null && changed('permissions')) {
    facts.push({ field: 'permissions', before: permissions(before.permissions), after: granted })
  }
  const roles = count(after.roleIds)
  if (roles !== null && !isNew && changed('roleIds')) {
    facts.push({ field: 'roleIds', before: count(before.roleIds), after: roles })
  }
  const affected = count(after.affectedEmployeeCount)
  if (affected !== null && affected > 0) {
    facts.push({ field: 'affectedEmployeeCount', before: null, after: affected })
  }
  return facts
}

/** Whether the change signed somebody out. */
export function signedOut(change: AccessChange): boolean {
  return change.after?.sessionsRevoked === true
}

const ACTIONS = [
  'EMPLOYEE_CREATED',
  'EMPLOYEE_PROFILE_UPDATED',
  'EMPLOYEE_ROLES_UPDATED',
  'EMPLOYEE_ENABLED',
  'EMPLOYEE_DISABLED',
  'EMPLOYEE_PASSWORD_RESET',
  'EMPLOYEE_ROLE_CREATED',
  'EMPLOYEE_ROLE_UPDATED',
] as const

/** The name of an action in words, when this screen knows it. */
export function actionLabel(action: string): MessageKey | null {
  const known = ACTIONS.find((candidate) => candidate === action)
  return known ? `admin.history.action.${known}` : null
}
