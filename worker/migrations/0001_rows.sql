-- Generic row store (docs/multi-device-plan.md "Sync"). One row per synced client row; the server never looks
-- inside `data`. `seq` is the server's change counter and the pull cursor.
CREATE TABLE IF NOT EXISTS row (
  tbl        TEXT    NOT NULL,
  id         TEXT    NOT NULL,
  updated_at INTEGER NOT NULL,
  updated_by TEXT    NOT NULL,
  deleted    INTEGER NOT NULL DEFAULT 0,
  seq        INTEGER NOT NULL,
  data       TEXT    NOT NULL,
  PRIMARY KEY (tbl, id)
);
CREATE INDEX IF NOT EXISTS row_seq ON row (seq);
