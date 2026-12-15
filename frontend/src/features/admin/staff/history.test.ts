import { describe, expect, it } from 'vitest'
import { PERMISSIONS } from '../model'
import { actionLabel, factsOf, signedOut } from './history'
import { PERMISSION_GROUPS, type AccessChange } from './model'

const change = (patch: Partial<AccessChange>): AccessChange => ({
  id: '5a000000-0000-4000-8000-000000000001',
  actorId: '5c0000ad-0000-4000-8000-0000000000ad',
  action: 'EMPLOYEE_PROFILE_UPDATED',
  entityType: 'Employee',
  entityId: '5e000000-0000-4000-8000-000000000001',
  reason: 'Sabab',
  before: null,
  after: {},
  createdAt: '2026-12-15T17:23:00.000Z',
  ...patch,
})

describe('factsOf', () => {
  it('says of a new employee who they are, and nothing that is true of every new employee', () => {
    const created = change({
      action: 'EMPLOYEE_CREATED',
      after: {
        id: 'x',
        displayName: 'Dilnoza',
        login: 'dilnoza.kassa',
        enabled: true,
        mustChangePassword: true,
        version: 1,
        roles: [],
        roleIds: [],
      },
    })

    expect(factsOf(created)).toEqual([
      { field: 'displayName', before: null, after: 'Dilnoza' },
      { field: 'login', before: null, after: 'dilnoza.kassa' },
    ])
  })

  it('says of an update only what is different afterwards', () => {
    const renamed = change({
      before: { displayName: 'Dilnoza', login: 'dilnoza.kassa', version: 1 },
      // The record keeps the whole state afterwards; most of it did not change.
      after: { displayName: 'Dilnoza Y.', login: 'dilnoza.kassa', enabled: true, roles: [] },
    })

    expect(factsOf(renamed)).toEqual([
      { field: 'displayName', before: 'Dilnoza', after: 'Dilnoza Y.' },
    ])
  })

  it('reads access being closed and opened', () => {
    expect(
      factsOf(
        change({
          action: 'EMPLOYEE_DISABLED',
          before: { enabled: true, version: 2 },
          after: { enabled: false, version: 3, sessionsRevoked: true },
        }),
      ),
    ).toEqual([{ field: 'enabled', before: true, after: false }])
  })

  it('counts roles before and after', () => {
    expect(
      factsOf(
        change({
          action: 'EMPLOYEE_ROLES_UPDATED',
          before: { roleIds: ['a'], version: 1 },
          after: { roleIds: ['a', 'b', 'c'], version: 2, sessionsRevoked: true },
        }),
      ),
    ).toEqual([{ field: 'roleIds', before: 1, after: 3 }])
  })

  it('reads a role change: name, state, permissions in their usual order, and who was signed out', () => {
    const updated = change({
      action: 'EMPLOYEE_ROLE_UPDATED',
      entityType: 'EmployeeRole',
      before: { name: 'Terimchi', active: true, version: 1, permissions: ['orders.pick'] },
      after: {
        name: 'Katta terimchi',
        active: false,
        version: 2,
        permissions: ['orders.pick', 'catalog.read', 'made.up'],
        affectedEmployeeCount: 2,
        sessionsRevoked: true,
      },
    })

    expect(factsOf(updated)).toEqual([
      { field: 'name', before: 'Terimchi', after: 'Katta terimchi' },
      { field: 'active', before: true, after: false },
      { field: 'permissions', before: ['orders.pick'], after: ['catalog.read', 'orders.pick'] },
      { field: 'affectedEmployeeCount', before: null, after: 2 },
    ])
  })

  it('leaves out a role change that signed nobody out, and survives a record it cannot read', () => {
    expect(
      factsOf(
        change({
          before: { name: 'A', permissions: [] },
          after: { name: 'A', permissions: [], affectedEmployeeCount: 0 },
        }),
      ),
    ).toEqual([])
    expect(factsOf(change({ before: null, after: null }))).toEqual([])
    expect(
      factsOf(change({ before: { name: 7 }, after: { name: { odd: true }, enabled: 'yes' } })),
    ).toEqual([])
  })
})

describe('what else the record says', () => {
  it('knows when a change signed somebody out', () => {
    expect(signedOut(change({ after: { sessionsRevoked: true } }))).toBe(true)
    expect(signedOut(change({ after: { sessionsRevoked: false } }))).toBe(false)
    expect(signedOut(change({ after: { sessionsRevoked: 'true' } }))).toBe(false)
    expect(signedOut(change({ after: null }))).toBe(false)
  })

  it('names the actions it knows and no others', () => {
    expect(actionLabel('EMPLOYEE_ROLES_UPDATED')).toBe(
      'admin.history.action.EMPLOYEE_ROLES_UPDATED',
    )
    expect(actionLabel('EMPLOYEE_ROLE_CREATED')).toBe('admin.history.action.EMPLOYEE_ROLE_CREATED')
    expect(actionLabel('AUTH_LOGIN')).toBeNull()
  })
})

describe('the permission groups of the role form', () => {
  it('hold every permission exactly once', () => {
    const grouped = PERMISSION_GROUPS.flatMap((group) => group.permissions)

    expect([...grouped].sort()).toEqual([...PERMISSIONS].sort())
    expect(new Set(grouped).size).toBe(grouped.length)
  })
})
