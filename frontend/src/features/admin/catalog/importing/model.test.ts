import { describe, expect, it } from 'vitest'
import {
  columnOf,
  importFileKind,
  importResultSchema,
  importReviewSchema,
  problemMessage,
  problemsToSay,
} from './model'

describe('importFileKind', () => {
  it('goes by how the name ends, whatever its case', () => {
    expect(importFileKind('narxlar.csv')).toBe('csv')
    expect(importFileKind('Narxlar 2026.XLSX')).toBe('xlsx')
    expect(importFileKind('arxiv.csv.xlsx')).toBe('xlsx')
  })

  it('takes nothing else', () => {
    for (const name of ['narxlar.xls', 'narxlar.csv.txt', 'csv', 'narxlar.xlsm', 'x.xlsxx', '']) {
      expect(importFileKind(name)).toBeNull()
    }
  })
})

describe('importReviewSchema', () => {
  const good = {
    row: 2,
    sku: 'WF-001',
    action: 'UPDATE',
    errors: [],
    product: { sku: 'WF-001', nameUz: 'Vafli', nameUzc: null, nameRu: '', nameEn: null },
  }
  const refused = {
    row: 3,
    sku: '',
    action: 'ERROR',
    errors: [{ field: 'row', code: 'COLUMN_COUNT', message: 'The row has an invalid number' }],
  }

  it('reads a review that can be saved', () => {
    const review = importReviewSchema.parse({
      previewToken: 't'.repeat(43),
      expiresAt: '2026-12-17T12:08:04.468Z',
      summary: { total: 1, created: 0, updated: 1, errors: 0 },
      rows: [good],
    })
    expect(review.rows[0]?.product).toEqual({
      nameUz: 'Vafli',
      nameUzc: null,
      nameRu: '',
      nameEn: null,
    })
  })

  it('reads a refused review: no token, and a refused row carries no product', () => {
    const review = importReviewSchema.parse({
      previewToken: null,
      expiresAt: null,
      summary: { total: 2, created: 0, updated: 1, errors: 1 },
      rows: [good, refused],
    })
    expect(review.previewToken).toBeNull()
    expect(review.rows[1]).toEqual({
      row: 3,
      sku: '',
      action: 'ERROR',
      errors: [{ field: 'row', code: 'COLUMN_COUNT' }],
    })
  })

  it('refuses an answer it cannot rely on', () => {
    const base = {
      previewToken: null,
      expiresAt: null,
      summary: { total: 1, created: 0, updated: 0, errors: 1 },
      rows: [refused],
    }
    expect(() => importReviewSchema.parse({ ...base, previewToken: '' })).toThrow()
    expect(() => importReviewSchema.parse({ ...base, expiresAt: 'tomorrow' })).toThrow()
    expect(() =>
      importReviewSchema.parse({ ...base, summary: { ...base.summary, errors: -1 } }),
    ).toThrow()
    expect(() => importReviewSchema.parse({ ...base, rows: [{ ...refused, row: 0 }] })).toThrow()
    expect(() =>
      importReviewSchema.parse({ ...base, rows: [{ ...refused, action: 'DELETE' }] }),
    ).toThrow()
  })
})

describe('importResultSchema', () => {
  it('reads what was saved', () => {
    expect(importResultSchema.parse({ created: 2, updated: 1, total: 3 })).toEqual({
      created: 2,
      updated: 1,
      total: 3,
    })
    expect(() => importResultSchema.parse({ created: 2.5, updated: 1, total: 3 })).toThrow()
  })
})

describe('columnOf', () => {
  it('names the column the way the file does', () => {
    expect(columnOf('sku')).toBe('sku')
    expect(columnOf('categoryId')).toBe('category_id')
    expect(columnOf('nameUzc')).toBe('name_uzc')
    expect(columnOf('piecesPerBlock')).toBe('pieces_per_block')
    expect(columnOf('prices.retail.BOX')).toBe('retail_box_price_uzs')
    expect(columnOf('prices.wholesale.PIECE')).toBe('wholesale_piece_price_uzs')
    expect(columnOf('allowedUnits')).toBe('allowed_units')
  })

  it('shows a field that only looks like an entry as the API names it', () => {
    expect(columnOf('constructor')).toBe('constructor')
    expect(columnOf('toString')).toBe('toString')
  })

  it('has no column for the row as a whole, and shows an unknown field as it came', () => {
    expect(columnOf('row')).toBeNull()
    expect(columnOf('shelfLife')).toBe('shelfLife')
  })
})

describe('problemMessage', () => {
  it('has words for every problem the API reports, and for one it does not know', () => {
    const codes = [
      'COLUMN_COUNT',
      'FORMULA',
      'PACKAGING',
      'INVALID_VALUE',
      'DUPLICATE_SKU',
      'CATEGORY_NOT_FOUND',
      'UZ_NAME_REQUIRED',
    ]
    expect(codes.map(problemMessage)).toEqual(codes.map((code) => `admin.import.problem.${code}`))
    expect(problemMessage('SOMETHING_NEW')).toBe('admin.import.problem.unknown')
    expect(problemMessage('toString')).toBe('admin.import.problem.unknown')
  })
})

describe('problemsToSay', () => {
  it('does not complain twice about a cell that holds a formula', () => {
    expect(
      problemsToSay([
        { field: 'prices.retail.BOX', code: 'FORMULA' },
        { field: 'categoryId', code: 'INVALID_VALUE' },
        { field: 'prices.retail.BOX', code: 'INVALID_VALUE' },
        { field: 'prices.wholesale.BOX', code: 'INVALID_VALUE' },
      ]),
    ).toEqual([
      { field: 'prices.retail.BOX', code: 'FORMULA' },
      { field: 'categoryId', code: 'INVALID_VALUE' },
      { field: 'prices.wholesale.BOX', code: 'INVALID_VALUE' },
    ])
  })

  it('says each problem once and keeps different problems of one cell', () => {
    expect(
      problemsToSay([
        { field: 'sku', code: 'DUPLICATE_SKU' },
        { field: 'sku', code: 'DUPLICATE_SKU' },
        { field: 'sku', code: 'INVALID_VALUE' },
        { field: 'packType', code: 'PACKAGING' },
        { field: 'piecesPerBox', code: 'PACKAGING' },
      ]),
    ).toEqual([
      { field: 'sku', code: 'DUPLICATE_SKU' },
      { field: 'sku', code: 'INVALID_VALUE' },
      { field: 'packType', code: 'PACKAGING' },
      { field: 'piecesPerBox', code: 'PACKAGING' },
    ])
  })
})
