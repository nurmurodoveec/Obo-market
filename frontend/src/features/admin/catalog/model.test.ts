import { describe, expect, it } from 'vitest'
import {
  categoryBody,
  checkProduct,
  draftOf,
  managedCategorySchema,
  managedProductSchema,
  normalizeProductFilter,
  piecesInBox,
  productBody,
  readAmount,
  readCount,
  type ProductDraft,
} from './model'
import { bar, chocolate, wafers } from './testing'

const stored = managedProductSchema.parse(wafers)
const storedBar = managedProductSchema.parse(bar)
const fields = (draft: ProductDraft, product = stored as typeof stored | null) =>
  checkProduct(draft, product).map((problem) => problem.field)

describe('reading what was typed', () => {
  it('takes a whole number from 1 that the database can hold', () => {
    expect(readCount(' 60 ')).toBe(60)
    expect(readCount('2147483647')).toBe(2147483647)
    for (const typed of ['', '0', '-1', '1.5', '06', '6 0', 'olti', '2147483648', '99999999999']) {
      expect(readCount(typed)).toBeNull()
    }
  })

  it('takes an amount with or without spaces between the thousands', () => {
    expect(readAmount('190000')).toBe(190000n)
    expect(readAmount(' 190 000 ')).toBe(190000n)
    expect(readAmount('190\u00a0000')).toBe(190000n)
    expect(readAmount('9223372036854775807')).toBe(9223372036854775807n)
    for (const typed of ['', '0', '015', '1.5', '1,5', '-5', '9223372036854775808', '1e5']) {
      expect(readAmount(typed)).toBeNull()
    }
  })

  it('works out the pieces in a box of type A from its blocks', () => {
    expect(piecesInBox(draftOf(storedBar))).toBe(720)
    expect(piecesInBox(draftOf(stored))).toBe(60)
    expect(piecesInBox({ ...draftOf(storedBar), blocksPerBox: '' })).toBeNull()
    expect(
      piecesInBox({ ...draftOf(storedBar), blocksPerBox: '50000', piecesPerBlock: '50000' }),
    ).toBeNull()
  })
})

describe('draftOf', () => {
  it('opens a stored product with the smaller package of its pack type', () => {
    expect(draftOf(stored)).toMatchObject({
      sku: 'WF-001',
      barcode: '4780000000011',
      nameEn: '',
      descriptionRu: '',
      packType: 'B',
      piecesPerBox: '60',
      blocksPerBox: '',
      retailBox: '16000',
      retailSmall: '300',
      wholesaleBox: '15000',
      wholesaleSmall: '',
      allowedUnits: ['PIECE', 'BOX'],
      active: true,
    })
    expect(draftOf(storedBar)).toMatchObject({
      packType: 'A',
      piecesPerBox: '',
      blocksPerBox: '12',
      piecesPerBlock: '60',
      retailSmall: '16000',
      wholesaleSmall: '15500',
      active: false,
    })
  })

  it('starts a new product on sale, in type B, sold by both packages', () => {
    expect(draftOf(null, chocolate.id)).toMatchObject({
      sku: '',
      categoryId: chocolate.id,
      packType: 'B',
      allowedUnits: ['BOX', 'PIECE'],
      active: true,
    })
    expect(draftOf(null).categoryId).toBe('')
  })
})

describe('checkProduct', () => {
  it('finds nothing wrong with what the API itself stored', () => {
    expect(checkProduct(draftOf(stored), stored)).toEqual([])
    expect(checkProduct(draftOf(storedBar), storedBar)).toEqual([])
  })

  it('asks for the SKU, the category and the Uzbek name of something new', () => {
    expect(
      fields({ ...draftOf(null), piecesPerBox: '60', retailBox: '1', wholesaleBox: '1' }, null),
    ).toEqual(['sku', 'categoryId', 'nameUz', 'retailBox', 'wholesaleBox'])
  })

  it('does not let a stored Uzbek name be taken away', () => {
    expect(fields({ ...draftOf(stored), nameUz: '  ' })).toEqual(['nameUz'])
  })

  it('leaves a record older than the name rule to the API', () => {
    const legacy = { ...stored, nameUz: '' }
    expect(checkProduct(draftOf(legacy), legacy)).toEqual([])
  })

  it('wants whole numbers for the packaging of the chosen type only', () => {
    expect(fields({ ...draftOf(stored), piecesPerBox: '0' })).toEqual(['piecesPerBox'])
    expect(
      fields({ ...draftOf(storedBar), blocksPerBox: '', piecesPerBlock: 'x' }, storedBar),
    ).toEqual(['blocksPerBox', 'piecesPerBlock'])
    // blocks of type B and pieces-per-box of type A are not looked at
    expect(fields({ ...draftOf(stored), blocksPerBox: 'x', piecesPerBlock: 'x' })).toEqual([])
    expect(fields({ ...draftOf(storedBar), piecesPerBox: 'x' }, storedBar)).toEqual([])
    expect(
      fields(
        {
          ...draftOf(storedBar),
          blocksPerBox: '50000',
          piecesPerBlock: '50000',
          retailSmall: '25000',
          wholesaleSmall: '25000',
        },
        storedBar,
      ),
    ).toEqual(['blocksPerBox'])
  })

  it('wants both prices of type A and the box price of type B', () => {
    expect(
      fields({ ...draftOf(storedBar), retailSmall: '', wholesaleBox: 'x' }, storedBar),
    ).toEqual(['retailSmall', 'wholesaleBox'])
    expect(fields({ ...draftOf(stored), retailSmall: '', wholesaleSmall: '' })).toEqual([])
    expect(fields({ ...draftOf(stored), retailSmall: '1.5' })).toEqual(['retailSmall'])
    expect(fields({ ...draftOf(stored), retailBox: '' })).toEqual(['retailBox'])
  })

  it('refuses a price that would make one piece cost nothing, and says the least', () => {
    // 60 pieces: 30 so'm rounds up to one so'm a piece, 29 rounds down to nothing
    expect(
      checkProduct({ ...draftOf(stored), retailBox: '30', wholesaleBox: '30' }, stored),
    ).toEqual([])
    expect(checkProduct({ ...draftOf(stored), wholesaleBox: '29' }, stored)).toEqual([
      { field: 'wholesaleBox', message: 'admin.catalog.problem.tooCheap', least: '30' },
    ])
    expect(checkProduct({ ...draftOf(storedBar), retailSmall: '29' }, storedBar)).toEqual([
      { field: 'retailSmall', message: 'admin.catalog.problem.tooCheap', least: '30' },
    ])
    expect(
      checkProduct({ ...draftOf(storedBar), retailSmall: '30', retailBox: '1' }, storedBar),
    ).toEqual([])
    // an odd number of pieces: 59 needs 30, since 29.5 would not do
    expect(fields({ ...draftOf(stored), piecesPerBox: '59', retailBox: '29' })).toEqual([
      'retailBox',
    ])
    expect(fields({ ...draftOf(stored), piecesPerBox: '59', retailBox: '30' })).toEqual([])
    // the box of type B is held to it even when the piece has a price of its own
    expect(fields({ ...draftOf(stored), retailBox: '29', retailSmall: '300' })).toEqual([
      'retailBox',
    ])
  })

  it('wants at least one package of the pack type on sale', () => {
    expect(fields({ ...draftOf(stored), allowedUnits: [] })).toEqual(['allowedUnits'])
    expect(fields({ ...draftOf(stored), allowedUnits: ['BLOCK'] })).toEqual(['allowedUnits'])
    expect(fields({ ...draftOf(stored), allowedUnits: ['PIECE'] })).toEqual([])
  })
})

describe('productBody', () => {
  it('sends a stored product back with its version, trimmed, blanks as null', () => {
    const body = productBody(
      {
        ...draftOf(stored),
        nameRu: '  Вафли новые ',
        nameUzc: '  ',
        barcode: ' ',
        descriptionUz: '',
        retailBox: '17 500',
      },
      stored,
    )

    expect(body).toEqual({
      version: 4,
      sku: 'WF-001',
      barcode: null,
      categoryId: chocolate.id,
      nameRu: 'Вафли новые',
      nameUz: 'Vafli',
      nameUzc: null,
      nameEn: null,
      descriptionRu: null,
      descriptionUz: null,
      packType: 'B',
      piecesPerBox: 60,
      blocksPerBox: null,
      piecesPerBlock: null,
      active: true,
      prices: { retail: { BOX: '17500', PIECE: '300' }, wholesale: { BOX: '15000' } },
      allowedUnits: ['PIECE', 'BOX'],
    })
  })

  it('sends a new type-A product without a version and with the box worked out', () => {
    const body = productBody(
      {
        ...draftOf(null, chocolate.id),
        sku: ' CH-002 ',
        nameUz: 'Shokolad',
        packType: 'A',
        blocksPerBox: '12',
        piecesPerBlock: '60',
        piecesPerBox: '999',
        retailBox: '190 000',
        retailSmall: '16 000',
        wholesaleBox: '180000',
        wholesaleSmall: '15500',
        allowedUnits: ['BLOCK', 'BOX'],
      },
      null,
    )

    expect(body).not.toHaveProperty('version')
    expect(body).toMatchObject({
      sku: 'CH-002',
      packType: 'A',
      piecesPerBox: 720,
      blocksPerBox: 12,
      piecesPerBlock: 60,
      prices: {
        retail: { BOX: '190000', BLOCK: '16000' },
        wholesale: { BOX: '180000', BLOCK: '15500' },
      },
      allowedUnits: ['BOX', 'BLOCK'],
    })
  })

  it('keeps the stored order of packages only while the choice is the same', () => {
    expect(
      productBody({ ...draftOf(stored), allowedUnits: ['BOX', 'PIECE'] }, stored).allowedUnits,
    ).toEqual(['PIECE', 'BOX'])
    expect(productBody({ ...draftOf(stored), allowedUnits: ['BOX'] }, stored).allowedUnits).toEqual(
      ['BOX'],
    )
    // packages of another pack type that were ticked earlier are not sent
    expect(
      productBody({ ...draftOf(stored), allowedUnits: ['BLOCK', 'PIECE', 'BOX'] }, stored)
        .allowedUnits,
    ).toEqual(['PIECE', 'BOX'])
  })
})

describe('categoryBody', () => {
  const category = managedCategorySchema.parse(chocolate)
  const draft = {
    nameRu: ' Шоколад ',
    nameUz: ' Shokolad ',
    nameUzc: ' ',
    nameEn: 'Chocolate',
    sortOrder: 5,
    active: false,
  }

  it('sends a stored category with its version and a new one without', () => {
    expect(categoryBody(draft, category)).toEqual({
      version: 2,
      nameRu: 'Шоколад',
      nameUz: 'Shokolad',
      nameUzc: null,
      nameEn: 'Chocolate',
      sortOrder: 5,
      active: false,
    })
    expect(categoryBody(draft, null)).not.toHaveProperty('version')
  })
})

describe('normalizeProductFilter', () => {
  it('keeps only what the API accepts', () => {
    expect(
      normalizeProductFilter({ query: '  vafli ', category: 'not-an-id', onSale: 'true', page: 0 }),
    ).toEqual({ query: 'vafli', category: null, onSale: 'true', page: 1 })
    expect(
      normalizeProductFilter({
        query: 'x'.repeat(300),
        category: chocolate.id,
        onSale: 'all',
        page: 3,
      }),
    ).toEqual({ query: 'x'.repeat(200), category: chocolate.id, onSale: 'all', page: 3 })
    expect(
      normalizeProductFilter({ query: '', category: null, onSale: 'all', page: 1.5 }).page,
    ).toBe(1)
  })
})
