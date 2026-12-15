-- V7: Add change_percent and fetched_at metadata for real-time synced market prices
ALTER TABLE catalog.crop_prices
    ADD COLUMN IF NOT EXISTS change_percent DECIMAL(6, 2),
    ADD COLUMN IF NOT EXISTS fetched_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_crop_prices_crop_live
    ON catalog.crop_prices (crop_id, price_date DESC, fetched_at DESC NULLS LAST, created_at DESC);
