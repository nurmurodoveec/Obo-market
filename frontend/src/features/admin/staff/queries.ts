import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import type { Session } from '@/features/auth/model'
import { adminKeys, whenBusy } from '../queries'
import {
  changeEmployee,
  createEmployee,
  createRole,
  fetchEmployees,
  fetchHistory,
  fetchRoles,
  updateRole,
  type EmployeeChange,
  type RoleDraft,
} from './api'
import type { Employee, Review, Role } from './model'

export const staffKeys = {
  all: ['admin', 'staff'] as const,
  roles: ['admin', 'staff', 'roles'] as const,
  employees: ['admin', 'staff', 'employees'] as const,
  employeeList: (query: string, page: number) =>
    ['admin', 'staff', 'employees', { query, page }] as const,
  history: (id: string, page: number) => ['admin', 'staff', 'history', id, page] as const,
}

/** Roles change rarely, but a stale list leads straight to a refused change: keep it fresh. */
const FRESH_FOR = 10_000

export function useRoles(enabled: boolean) {
  return useQuery({
    queryKey: staffKeys.roles,
    queryFn: ({ signal }) => fetchRoles(signal),
    enabled,
    retry: whenBusy,
    staleTime: FRESH_FOR,
  })
}

export function useEmployees(query: string, page: number, enabled: boolean) {
  return useQuery({
    queryKey: staffKeys.employeeList(query, page),
    queryFn: ({ signal }) => fetchEmployees(query, page, signal),
    enabled,
    retry: whenBusy,
    placeholderData: keepPreviousData,
    staleTime: FRESH_FOR,
  })
}

export function useHistory(id: string, page: number, enabled: boolean) {
  return useQuery({
    queryKey: staffKeys.history(id, page),
    queryFn: ({ signal }) => fetchHistory(id, page, signal),
    enabled,
    retry: whenBusy,
    placeholderData: keepPreviousData,
    staleTime: FRESH_FOR,
  })
}

/**
 * After any change to roles or employees everything about staff is read again, and so is what
 * the signed-in user may do. A refusal re-reads too: its usual reason is a list out of date.
 */
function useRefreshStaff() {
  const queryClient = useQueryClient()
  return () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: staffKeys.all }),
      queryClient.invalidateQueries({ queryKey: adminKeys.access }),
      queryClient.invalidateQueries({ queryKey: adminKeys.accounts }),
    ])
}

export function useSaveRole(session: Session) {
  const refresh = useRefreshStaff()
  return useMutation({
    mutationFn: ({
      role,
      draft,
      review,
    }: {
      role: Role | null
      draft: RoleDraft
      review: Review
    }) => (role ? updateRole(role, draft, review, session) : createRole(draft, review, session)),
    onSettled: refresh,
  })
}

export function useCreateEmployee(session: Session) {
  const refresh = useRefreshStaff()
  return useMutation({
    // The answer may hold a temporary password: it is dropped from the cache of answers as soon
    // as the page that asked is gone, instead of staying in memory for minutes.
    gcTime: 0,
    mutationFn: ({
      employee,
      review,
    }: {
      employee: { displayName: string; login: string }
      review: Review
    }) => createEmployee(employee, review, session),
    onSettled: refresh,
  })
}

export function useChangeEmployee(session: Session) {
  const refresh = useRefreshStaff()
  return useMutation({
    // The answer may hold a temporary password: it is dropped from the cache of answers as soon
    // as the page that asked is gone, instead of staying in memory for minutes.
    gcTime: 0,
    mutationFn: ({
      employee,
      change,
      review,
    }: {
      employee: Employee
      change: EmployeeChange
      review: Review
    }) => changeEmployee(employee, change, review, session),
    onSettled: refresh,
  })
}
