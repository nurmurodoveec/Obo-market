import { z } from 'zod'
import { quoteSchema } from '@/features/cart/model'
import type { MessageKey } from '@/shared/i18n/messages'

/** Contract: api/openapi/ordering.yaml. */
export const DELIVERY_METHODS = ['STORE', 'PARKING', 'DRIVER', 'TROLLEY'] as const
export type DeliveryMethod = (typeof DELIVERY_METHODS)[number]

const ORDER_STATUSES = [
  'NEW',
  'CONFIRMED',
  'PREPARING',
  'READY',
  'DELIVERING',
  'COMPLETED',
  'CANCELLED',
  'PICKING',
  'ISSUED',
] as const

const tokenSchema = z.string().regex(/^[A-Za-z0-9_-]{43}$/)

/** What the buyer types on the checkout page. Every field is text; blank means "not given". */
export interface FulfillmentForm {
  deliveryMethod: DeliveryMethod
  contactName: string
  contactPhone: string
  carNumber: string
  deliveryAddress: string
  deliveryDetails: string
  note: string
}
export type FulfillmentField = Exclude<keyof FulfillmentForm, 'deliveryMethod' | 'note'>

/** Which fields each delivery method shows besides the name, phone and note. */
export const METHOD_FIELDS: Record<DeliveryMethod, readonly FulfillmentField[]> = {
  STORE: [],
  PARKING: ['carNumber', 'deliveryDetails'],
  DRIVER: ['deliveryAddress', 'deliveryDetails'],
  TROLLEY: ['deliveryDetails'],
}

/**
 * What is still missing for the chosen delivery method, by field. The API applies the same
 * rules; checking here lets the buyer fix the form before anything is sent.
 */
export function fulfillmentProblems(
  form: FulfillmentForm,
): Partial<Record<FulfillmentField, MessageKey>> {
  const given = (field: FulfillmentField) => form[field].trim() !== ''
  const problems: Partial<Record<FulfillmentField, MessageKey>> = {}
  const require = (field: FulfillmentField) => {
    if (!given(field)) problems[field] = `checkout.required.${field}`
  }
  require('contactName')
  if (form.deliveryMethod === 'PARKING') {
    require('contactPhone')
    require('carNumber')
  }
  if (form.deliveryMethod === 'DRIVER') {
    require('contactPhone')
    require('deliveryAddress')
  }
  if (form.deliveryMethod === 'TROLLEY' && !given('contactPhone')) require('deliveryDetails')
  return problems
}

/** The form as the API expects it: blank answers become null. */
export function toFulfillment(form: FulfillmentForm) {
  const text = (value: string) => value.trim() || null
  return {
    deliveryMethod: form.deliveryMethod,
    contactName: form.contactName.trim(),
    contactPhone: text(form.contactPhone),
    carNumber: form.deliveryMethod === 'PARKING' ? text(form.carNumber) : null,
    deliveryAddress: form.deliveryMethod === 'DRIVER' ? text(form.deliveryAddress) : null,
    deliveryDetails: text(form.deliveryDetails),
    note: text(form.note),
  }
}
export type Fulfillment = ReturnType<typeof toFulfillment>

export const orderSchema = z.object({
  id: z.uuid(),
  number: z.string().min(1).max(40),
  currency: z.literal('UZS'),
  totalUzs: z.string().regex(/^[1-9][0-9]{0,18}$/),
  deliveryMethod: z.enum(DELIVERY_METHODS),
  status: z.enum(ORDER_STATUSES),
  createdAt: z.iso.datetime(),
  /** Lets a guest look the order up again; null for a signed-in customer. */
  publicToken: tokenSchema.nullable(),
})
export type Order = z.infer<typeof orderSchema>

/** A guest's order as the look-up returns it. */
export const guestOrderSchema = orderSchema.omit({ id: true, publicToken: true })
export type GuestOrder = z.infer<typeof guestOrderSchema>

export const submitResultSchema = z.discriminatedUnion('outcome', [
  z.object({ outcome: z.literal('ORDER'), order: orderSchema }),
  /** Something changed since the quote; nothing was ordered and this is today's quote. */
  z.object({ outcome: z.literal('REQUOTE'), quote: quoteSchema }),
  /** The customer pays first; `id` names the payment step. */
  z.object({ outcome: z.literal('PAYMENT'), id: z.uuid() }),
])
export type SubmitResult = z.infer<typeof submitResultSchema>
