/** Sample catalog records for the tests of the administrator's catalog screens. */
export const chocolate = {
  id: '6c000000-0000-4000-8000-000000000001',
  nameRu: 'Шоколад',
  nameUz: 'Shokolad',
  nameUzc: null,
  nameEn: 'Chocolate',
  sortOrder: 10,
  active: true,
  version: 2,
  productCount: 2,
}

export const seasonal = {
  ...chocolate,
  id: '6c000000-0000-4000-8000-000000000002',
  nameRu: 'Сезонное',
  nameUz: 'Mavsumiy',
  nameEn: null,
  sortOrder: 20,
  active: false,
  version: 6,
  productCount: 0,
}

/** Type B: 60 pieces in a box, the piece has a retail price of its own. */
export const wafers = {
  id: '7a000000-0000-4000-8000-000000000001',
  sku: 'WF-001',
  barcode: '4780000000011',
  categoryId: chocolate.id,
  nameRu: 'Вафли',
  nameUz: 'Vafli',
  nameUzc: 'Вафлилар',
  nameEn: null,
  descriptionRu: null,
  descriptionUz: 'Qarsildoq vafli',
  packType: 'B',
  piecesPerBox: 60,
  blocksPerBox: null,
  piecesPerBlock: null,
  imageUrl: null,
  active: true,
  prices: { retail: { BOX: '16000', PIECE: '300' }, wholesale: { BOX: '15000' } },
  allowedUnits: ['PIECE', 'BOX'],
  version: 4,
  createdAt: '2026-11-02T08:09:10.000Z',
  updatedAt: '2026-12-01T00:00:00.000Z',
}

/** Type A: 12 blocks of 60 pieces, archived, with a photo. */
export const bar = {
  ...wafers,
  id: '7a000000-0000-4000-8000-000000000002',
  sku: 'CH-001',
  barcode: null,
  nameRu: 'Батончик',
  nameUz: 'Batonchik',
  nameUzc: null,
  descriptionUz: null,
  packType: 'A',
  piecesPerBox: 720,
  blocksPerBox: 12,
  piecesPerBlock: 60,
  imageUrl: '/api/media/0f8fad5b-d9cb-469f-a165-70867728950e.webp',
  active: false,
  prices: {
    retail: { BOX: '190000', BLOCK: '16000' },
    wholesale: { BOX: '180000', BLOCK: '15500' },
  },
  allowedUnits: ['BOX', 'BLOCK'],
  version: 7,
}

/** Archived before prices were required: stored with none. */
export const unpriced = {
  ...wafers,
  id: '7a000000-0000-4000-8000-000000000003',
  sku: 'OLD-001',
  nameRu: 'Старый товар',
  nameUz: 'Eski mahsulot',
  active: false,
  prices: { retail: {}, wholesale: {} },
  allowedUnits: ['BOX', 'PIECE'],
  version: 2,
}
