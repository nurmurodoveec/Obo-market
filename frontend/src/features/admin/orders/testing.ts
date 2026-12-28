/** Sample orders for the tests of the order screens, as the API sends them. */
export const ORDER = '0d000000-0000-4000-8000-000000000001'
export const NUMBER = 'OBO-0123456789ABCDEF0123456789ABCDEF'

export const line = (patch: Record<string, unknown> = {}) => ({
  position: 1,
  sku: 'TEA-100',
  nameRu: 'Чай чёрный',
  nameUz: 'Qora choy',
  piecesPerBox: 24,
  unit: 'BOX',
  quantity: 2,
  unitPriceUzs: '150000',
  lineTotalUzs: '300000',
  fulfilledQuantity: 0,
  fulfillmentSource: null,
  ...patch,
})

export const summary = (patch: Record<string, unknown> = {}) => ({
  id: ORDER,
  number: NUMBER,
  totalUzs: '300000',
  deliveryMethod: 'STORE',
  status: 'NEW',
  createdAt: '2026-12-15T14:06:00.000Z',
  origin: 'CUSTOMER',
  version: 1,
  updatedAt: '2026-12-15T14:06:00.000Z',
  customer: {
    id: '3d8c88ec-d781-46d5-9f2b-bf171ea1a14e',
    displayName: 'Aziz Karimov',
    phone: '+998901234567',
  },
  contactName: 'Aziz',
  contactPhone: '+998901234567',
  ...patch,
})

export const created = {
  id: '0e000000-0000-4000-8000-000000000001',
  action: 'ORDER_CREATED',
  fromStatus: null,
  toStatus: 'NEW',
  reason: null,
  createdAt: '2026-12-15T14:06:00.000Z',
  actor: null,
}

export const order = (patch: Record<string, unknown> = {}) => {
  const { contactName, contactPhone, ...rest } = summary()
  return {
    ...rest,
    inventoryWorkflow: 'LEGACY',
    requestedAt: null,
    fulfillment: {
      contactName,
      contactPhone,
      carNumber: null,
      deliveryAddress: null,
      deliveryDetails: null,
      note: null,
    },
    items: [line()],
    events: [created],
    ...patch,
  }
}
