CREATE TABLE banners (
  id TEXT PRIMARY KEY,
  sha TEXT NOT NULL,
  title TEXT NOT NULL DEFAULT '',
  link_kind TEXT NOT NULL CHECK (link_kind IN ('NONE','CATEGORY','PRODUCT')),
  link_id TEXT,
  position INTEGER NOT NULL,
  active INTEGER NOT NULL DEFAULT 1,
  created_by TEXT NOT NULL,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  CHECK ((link_kind = 'NONE') = (link_id IS NULL))
);
CREATE INDEX banners_active_position ON banners(active, position);
