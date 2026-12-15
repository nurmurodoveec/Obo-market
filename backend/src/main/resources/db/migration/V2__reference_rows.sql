-- The two single-row settings tables each hold exactly one row, 'obo'. The running system created
-- them in its own migrations; a database built from this baseline needs them too.
INSERT INTO shop_settings (id) VALUES ('obo') ON CONFLICT (id) DO NOTHING;
INSERT INTO payment_qr_configuration (id) VALUES ('obo') ON CONFLICT (id) DO NOTHING;
