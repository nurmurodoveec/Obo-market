import { describe, expect, it } from 'vitest'
import { fulfillmentProblems, toFulfillment, type FulfillmentForm } from './model'

const form = (patch: Partial<FulfillmentForm>): FulfillmentForm => ({
  deliveryMethod: 'STORE',
  contactName: 'Aziz',
  contactPhone: '',
  carNumber: '',
  deliveryAddress: '',
  deliveryDetails: '',
  note: '',
  ...patch,
})

describe('fulfillmentProblems', () => {
  it('always needs a name, and nothing else for pickup at the shop', () => {
    expect(fulfillmentProblems(form({}))).toEqual({})
    expect(fulfillmentProblems(form({ contactName: '  ' }))).toEqual({
      contactName: 'checkout.required.contactName',
    })
  })

  it('needs a phone and the car number for the car park', () => {
    expect(fulfillmentProblems(form({ deliveryMethod: 'PARKING' }))).toEqual({
      contactPhone: 'checkout.required.contactPhone',
      carNumber: 'checkout.required.carNumber',
    })
    expect(
      fulfillmentProblems(
        form({ deliveryMethod: 'PARKING', contactPhone: '901234567', carNumber: '01 A 123 BC' }),
      ),
    ).toEqual({})
  })

  it('needs a phone and an address for a driver', () => {
    expect(fulfillmentProblems(form({ deliveryMethod: 'DRIVER' }))).toEqual({
      contactPhone: 'checkout.required.contactPhone',
      deliveryAddress: 'checkout.required.deliveryAddress',
    })
  })

  it('needs a phone or another way to reach the collector for a trolley', () => {
    expect(fulfillmentProblems(form({ deliveryMethod: 'TROLLEY' }))).toEqual({
      deliveryDetails: 'checkout.required.deliveryDetails',
    })
    expect(
      fulfillmentProblems(form({ deliveryMethod: 'TROLLEY', contactPhone: '901234567' })),
    ).toEqual({})
    expect(
      fulfillmentProblems(form({ deliveryMethod: 'TROLLEY', deliveryDetails: '3-qator' })),
    ).toEqual({})
  })
})

describe('toFulfillment', () => {
  it('trims answers, sends blanks as null and drops what the method does not use', () => {
    expect(
      toFulfillment(
        form({
          deliveryMethod: 'DRIVER',
          contactName: ' Aziz ',
          contactPhone: ' 90 123 45 67 ',
          carNumber: '01 A 123 BC',
          deliveryAddress: ' Chorsu, 12 ',
          note: '   ',
        }),
      ),
    ).toEqual({
      deliveryMethod: 'DRIVER',
      contactName: 'Aziz',
      contactPhone: '90 123 45 67',
      carNumber: null,
      deliveryAddress: 'Chorsu, 12',
      deliveryDetails: null,
      note: null,
    })
  })
})
