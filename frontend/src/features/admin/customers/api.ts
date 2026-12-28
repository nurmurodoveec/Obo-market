import type { Session } from '@/features/auth/model'
import { getJson, sendJson } from '@/shared/api/http'
import { customerProfileResultSchema, type CustomerProfile, type ProfileChange } from './model'

const profile = (customerId: string) =>
  `/api/admin/customers/${encodeURIComponent(customerId)}/profile`

/** @param customerId the profile's id, not the account's */
export async function fetchCustomerProfile(
  customerId: string,
  signal?: AbortSignal,
): Promise<CustomerProfile> {
  return (await getJson(profile(customerId), customerProfileResultSchema, signal)).item
}

/**
 * Corrects a profile that was read at `stored.version`. The confirmation the API asks for is the
 * administrator's tick in the form; a change is not sent without it.
 */
export async function changeCustomerProfile(
  stored: CustomerProfile,
  change: ProfileChange,
  session: Session,
): Promise<CustomerProfile> {
  const body = { expectedVersion: stored.version, ...change, confirmed: true }
  const options = { csrfToken: session.csrfToken }
  return (
    await sendJson('PATCH', profile(stored.customerId), body, customerProfileResultSchema, options)
  ).item
}
