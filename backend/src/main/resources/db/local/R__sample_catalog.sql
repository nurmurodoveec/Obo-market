-- Sample catalog for local development only (profile `local`). Invented data, not the shop's.
-- Repeatable: it runs again whenever this file changes and never touches rows it did not create.

INSERT INTO categories (id, name_uz, name_ru, name_uzc, name_en, sort_order, active) VALUES
  ('5a000000-0000-4000-8000-000000000001', 'Shokolad',  'Шоколад',  'Шоколад',  'Chocolate', 10, true),
  ('5a000000-0000-4000-8000-000000000002', 'Pechenye',  'Печенье',  'Печенье',  'Biscuits',  20, true),
  ('5a000000-0000-4000-8000-000000000003', 'Marmelad',  'Мармелад', 'Мармелад', 'Gummies',   30, true),
  ('5a000000-0000-4000-8000-000000000004', 'Saqich',    'Жвачка',   NULL,       NULL,        40, true),
  ('5a000000-0000-4000-8000-000000000005', 'Arxiv',     'Архив',    NULL,       NULL,        90, false)
ON CONFLICT (id) DO NOTHING;

-- Type A: box > block > piece, sold by the box and the block.
INSERT INTO products (id, sku, category_id, name_uz, name_ru, name_uzc, name_en, description_uz, description_ru,
                      pack_type, pieces_per_box, blocks_per_box, pieces_per_block, allowed_units, active) VALUES
  ('5b000000-0000-4000-8000-000000000001', 'SAMPLE-A01', '5a000000-0000-4000-8000-000000000001',
   'Sutli shokolad batoncha 40 g', 'Молочный шоколадный батончик 40 г', 'Сутли шоколад батонча 40 г', 'Milk chocolate bar 40 g',
   'Sutli shokolad, karamel qatlami bilan.', 'Молочный шоколад с карамельной прослойкой.', 'A', 288, 12, 24, NULL, true),
  ('5b000000-0000-4000-8000-000000000002', 'SAMPLE-A02', '5a000000-0000-4000-8000-000000000001',
   'Qora shokolad 70% 90 g', 'Тёмный шоколад 70% 90 г', NULL, 'Dark chocolate 70% 90 g', NULL, NULL, 'A', 100, 5, 20, NULL, true),
  ('5b000000-0000-4000-8000-000000000003', 'SAMPLE-A03', '5a000000-0000-4000-8000-000000000001',
   'Yong‘oqli shokolad 85 g', 'Шоколад с орехами 85 г', NULL, NULL, NULL, NULL, 'A', 120, 6, 20, '{BOX}', true),
  ('5b000000-0000-4000-8000-000000000004', 'SAMPLE-A04', '5a000000-0000-4000-8000-000000000002',
   'Sariyog‘li pechenye 120 g', 'Сливочное печенье 120 г', 'Сариёғли печенье 120 г', 'Butter biscuits 120 g', NULL, NULL, 'A', 144, 6, 24, NULL, true),
  ('5b000000-0000-4000-8000-000000000005', 'SAMPLE-A05', '5a000000-0000-4000-8000-000000000002',
   'Kakaoli sendvich pechenye 95 g', 'Печенье-сэндвич с какао 95 г', NULL, 'Cocoa sandwich biscuits 95 g', NULL, NULL, 'A', 192, 8, 24, NULL, true),
  ('5b000000-0000-4000-8000-000000000006', 'SAMPLE-A06', '5a000000-0000-4000-8000-000000000003',
   'Mevali marmelad ayiqchalar 80 g', 'Мармелад «мишки» фруктовый 80 г', NULL, 'Fruit gummy bears 80 g', NULL, NULL, 'A', 240, 10, 24, NULL, true),
  ('5b000000-0000-4000-8000-000000000007', 'SAMPLE-A07', '5a000000-0000-4000-8000-000000000003',
   '', 'Мармелад кислые червячки 80 г', NULL, NULL, NULL, NULL, 'A', 240, 10, 24, NULL, true),
  ('5b000000-0000-4000-8000-000000000008', 'SAMPLE-A08', '5a000000-0000-4000-8000-000000000004',
   'Yalpizli saqich', 'Жвачка мятная', NULL, 'Mint chewing gum', NULL, NULL, 'A', 600, 20, 30, NULL, true),
  ('5b000000-0000-4000-8000-000000000009', 'SAMPLE-A09', '5a000000-0000-4000-8000-000000000001',
   'Sotuvdan olingan shokolad', 'Шоколад, снятый с продажи', NULL, NULL, NULL, NULL, 'A', 100, 5, 20, NULL, false),
  ('5b000000-0000-4000-8000-000000000010', 'SAMPLE-A10', '5a000000-0000-4000-8000-000000000005',
   'Arxivdagi mahsulot', 'Товар из архива', NULL, NULL, NULL, NULL, 'A', 100, 5, 20, NULL, true)
ON CONFLICT (id) DO NOTHING;

-- Type B: box > piece, sold by the box and the piece.
INSERT INTO products (id, sku, barcode, category_id, name_uz, name_ru, name_en,
                      pack_type, pieces_per_box, allowed_units, active) VALUES
  ('5b000000-0000-4000-8000-000000000011', 'SAMPLE-B01', '4780000000011', '5a000000-0000-4000-8000-000000000001',
   'Shokoladli konfet assorti 1 kg', 'Шоколадные конфеты ассорти 1 кг', 'Assorted chocolates 1 kg', 'B', 6, NULL, true),
  ('5b000000-0000-4000-8000-000000000012', 'SAMPLE-B02', NULL, '5a000000-0000-4000-8000-000000000002',
   'Vafli tort 250 g', 'Вафельный торт 250 г', 'Wafer cake 250 g', 'B', 60, NULL, true),
  ('5b000000-0000-4000-8000-000000000013', 'SAMPLE-B03', NULL, '5a000000-0000-4000-8000-000000000003',
   'Marmelad banka 600 g', 'Мармелад в банке 600 г', 'Gummies jar 600 g', 'B', 12, '{PIECE,BOX}', true)
ON CONFLICT (id) DO NOTHING;

-- Every active product needs retail and wholesale prices for the box, and type A also for the block.
INSERT INTO product_prices (product_id, pack_type, tier, unit, price_uzs)
SELECT p.id, p.pack_type, v.tier::"PriceTier", v.unit::"SaleUnit", v.price
FROM (VALUES
  ('SAMPLE-A01', 'RETAIL', 'BOX', 1152000), ('SAMPLE-A01', 'RETAIL', 'BLOCK', 98000),
  ('SAMPLE-A01', 'WHOLESALE', 'BOX', 1094000), ('SAMPLE-A01', 'WHOLESALE', 'BLOCK', 93000),
  ('SAMPLE-A02', 'RETAIL', 'BOX', 1450000), ('SAMPLE-A02', 'RETAIL', 'BLOCK', 296000),
  ('SAMPLE-A02', 'WHOLESALE', 'BOX', 1380000), ('SAMPLE-A02', 'WHOLESALE', 'BLOCK', 281000),
  ('SAMPLE-A03', 'RETAIL', 'BOX', 1560000), ('SAMPLE-A03', 'RETAIL', 'BLOCK', 265000),
  ('SAMPLE-A03', 'WHOLESALE', 'BOX', 1480000), ('SAMPLE-A03', 'WHOLESALE', 'BLOCK', 252000),
  ('SAMPLE-A04', 'RETAIL', 'BOX', 864000), ('SAMPLE-A04', 'RETAIL', 'BLOCK', 147000),
  ('SAMPLE-A04', 'WHOLESALE', 'BOX', 820000), ('SAMPLE-A04', 'WHOLESALE', 'BLOCK', 139000),
  ('SAMPLE-A05', 'RETAIL', 'BOX', 960000), ('SAMPLE-A05', 'RETAIL', 'BLOCK', 122000),
  ('SAMPLE-A05', 'WHOLESALE', 'BOX', 912000), ('SAMPLE-A05', 'WHOLESALE', 'BLOCK', 116000),
  ('SAMPLE-A06', 'RETAIL', 'BOX', 1680000), ('SAMPLE-A06', 'RETAIL', 'BLOCK', 171000),
  ('SAMPLE-A06', 'WHOLESALE', 'BOX', 1596000), ('SAMPLE-A06', 'WHOLESALE', 'BLOCK', 162000),
  ('SAMPLE-A07', 'RETAIL', 'BOX', 1680000), ('SAMPLE-A07', 'RETAIL', 'BLOCK', 171000),
  ('SAMPLE-A07', 'WHOLESALE', 'BOX', 1596000), ('SAMPLE-A07', 'WHOLESALE', 'BLOCK', 162000),
  ('SAMPLE-A08', 'RETAIL', 'BOX', 480000), ('SAMPLE-A08', 'RETAIL', 'BLOCK', 25000),
  ('SAMPLE-A08', 'WHOLESALE', 'BOX', 456000), ('SAMPLE-A08', 'WHOLESALE', 'BLOCK', 23500),
  ('SAMPLE-A10', 'RETAIL', 'BOX', 500000), ('SAMPLE-A10', 'RETAIL', 'BLOCK', 102000),
  ('SAMPLE-A10', 'WHOLESALE', 'BOX', 480000), ('SAMPLE-A10', 'WHOLESALE', 'BLOCK', 98000),
  ('SAMPLE-B01', 'RETAIL', 'BOX', 486000), ('SAMPLE-B01', 'WHOLESALE', 'BOX', 462000),
  ('SAMPLE-B02', 'RETAIL', 'BOX', 16000), ('SAMPLE-B02', 'WHOLESALE', 'BOX', 15000),
  ('SAMPLE-B03', 'RETAIL', 'BOX', 540000), ('SAMPLE-B03', 'RETAIL', 'PIECE', 48000),
  ('SAMPLE-B03', 'WHOLESALE', 'BOX', 513000), ('SAMPLE-B03', 'WHOLESALE', 'PIECE', 45500)
) AS v(sku, tier, unit, price)
JOIN products p ON p.sku = v.sku
ON CONFLICT (product_id, tier, unit) DO NOTHING;
