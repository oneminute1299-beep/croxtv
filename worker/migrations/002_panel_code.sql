ALTER TABLE panels ADD COLUMN panel_code TEXT;
CREATE UNIQUE INDEX IF NOT EXISTS idx_panels_code ON panels(panel_code) WHERE panel_code IS NOT NULL;
