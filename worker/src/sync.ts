/*
 * Sync API on the generic row store (docs/multi-device-plan.md, decisions #45–#47, #54).
 * Newest updated_at wins per row (ties broken by device id); rows are never merged field by field.
 * Rows of the `checkin` table are frozen: the first write wins and later writes are ignored (#47).
 */

export const SYNCED_TABLES = new Set([
  "food", "serving_unit", "recipe", "recipe_ingredient", "meal_slot", "plan_entry", "entry_ingredient",
  "measurement", "garmin_energy", "phase", "forecast", "checkin", "setting",
]);
export const FROZEN_TABLES = new Set(["checkin"]);

export const MAX_PUSH_ROWS = 500;
export const PULL_PAGE = 1000;
const MAX_ID = 64;
const MAX_DATA = 64 * 1024;
/** Stamps further ahead than this are clamped, so a device with a wrong clock cannot win every row for months. */
const MAX_FUTURE_MS = 24 * 60 * 60 * 1000;

export interface SyncRow {
  tbl: string;
  id: string;
  updatedAt: number;
  updatedBy: string;
  deleted: boolean;
  /** The client row as JSON text (empty object for tombstones). */
  data: string;
}

export interface PulledRow extends SyncRow {
  seq: number;
}

export class BadRequest extends Error {}

export function validate(input: unknown, now: number): SyncRow[] {
  const rows = (input as { rows?: unknown })?.rows;
  if (!Array.isArray(rows)) throw new BadRequest("rows must be an array");
  if (rows.length > MAX_PUSH_ROWS) throw new BadRequest(`at most ${MAX_PUSH_ROWS} rows per push`);
  return rows.map((r, i) => {
    const o = r as Record<string, unknown>;
    const where = `row ${i}`;
    if (typeof o.tbl !== "string" || !SYNCED_TABLES.has(o.tbl)) throw new BadRequest(`${where}: unknown table`);
    if (typeof o.id !== "string" || o.id.length === 0 || o.id.length > MAX_ID) throw new BadRequest(`${where}: bad id`);
    if (typeof o.updatedAt !== "number" || !Number.isSafeInteger(o.updatedAt) || o.updatedAt < 0) throw new BadRequest(`${where}: bad updatedAt`);
    if (typeof o.updatedBy !== "string" || o.updatedBy.length === 0 || o.updatedBy.length > MAX_ID) throw new BadRequest(`${where}: bad updatedBy`);
    const deleted = o.deleted === true;
    const data = deleted ? "{}" : o.data;
    if (typeof data !== "string" || data.length > MAX_DATA) throw new BadRequest(`${where}: bad data`);
    try { JSON.parse(data); } catch { throw new BadRequest(`${where}: data is not JSON`); }
    return { tbl: o.tbl, id: o.id, updatedAt: Math.min(o.updatedAt, now + MAX_FUTURE_MS), updatedBy: o.updatedBy, deleted, data };
  });
}

/**
 * Writes [rows] in one SQL statement (the free plan allows 50 queries per request and 100 bound parameters per
 * query, so the rows travel as one JSON parameter). Accepted rows get the next server sequence numbers.
 * Returns the highest sequence number afterwards.
 */
export async function push(db: D1Database, rows: SyncRow[]): Promise<{ maxSeq: number }> {
  if (rows.length > 0) {
    await db.prepare(
      `INSERT INTO row (tbl, id, updated_at, updated_by, deleted, seq, data)
       SELECT j.value ->> 'tbl', j.value ->> 'id', j.value ->> 'updatedAt', j.value ->> 'updatedBy',
              j.value ->> 'deleted', ${SEQ_BASE} + j.key + 1, j.value ->> 'data'
       FROM json_each(?1) AS j WHERE true
       ON CONFLICT (tbl, id) DO UPDATE SET
         updated_at = excluded.updated_at, updated_by = excluded.updated_by, deleted = excluded.deleted,
         seq = excluded.seq, data = excluded.data
       WHERE row.tbl NOT IN (${[...FROZEN_TABLES].map((t) => `'${t}'`).join(",")})
         AND (excluded.updated_at > row.updated_at
              OR (excluded.updated_at = row.updated_at AND excluded.updated_by > row.updated_by))`,
    ).bind(JSON.stringify(rows.map((r) => ({ ...r, deleted: r.deleted ? 1 : 0 })))).run();
  }
  return { maxSeq: await maxSeq(db) };
}

/** Highest sequence number handed out so far, also across a reset (the counter keeps the floor). */
const SEQ_BASE = "MAX((SELECT COALESCE(MAX(seq), 0) FROM row), COALESCE((SELECT floor FROM counter WHERE id = 1), 0))";

export async function maxSeq(db: D1Database): Promise<number> {
  const r = await db.prepare(`SELECT ${SEQ_BASE} AS s`).first<{ s: number }>();
  return r?.s ?? 0;
}

/** The confirmation text a reset request must carry. */
export const RESET_CONFIRMATION = "delete everything";

/**
 * Deletes every row ("Delete all server data", decision #58). Sequence numbers keep growing, so clients that pull
 * afterwards get every new row. Meant for before the phone's first sync: devices keep what they already hold.
 */
export async function reset(db: D1Database): Promise<{ deleted: number; maxSeq: number }> {
  const count = await db.prepare("SELECT COUNT(*) AS n FROM row").first<{ n: number }>();
  await db.batch([
    db.prepare(`UPDATE counter SET floor = ${SEQ_BASE} WHERE id = 1`),
    db.prepare("DELETE FROM row"),
  ]);
  return { deleted: count?.n ?? 0, maxSeq: await maxSeq(db) };
}

/** Rows changed after [since], oldest change first. `next` is the cursor for the following call. */
export async function pull(db: D1Database, since: number, limit = PULL_PAGE): Promise<{ rows: PulledRow[]; next: number; more: boolean }> {
  const n = Math.max(1, Math.min(limit, PULL_PAGE));
  const res = await db.prepare(
    "SELECT tbl, id, updated_at, updated_by, deleted, seq, data FROM row WHERE seq > ?1 ORDER BY seq LIMIT ?2",
  ).bind(since, n + 1).all<{ tbl: string; id: string; updated_at: number; updated_by: string; deleted: number; seq: number; data: string }>();
  const all = res.results;
  const page = all.slice(0, n);
  return {
    rows: page.map((r) => ({ tbl: r.tbl, id: r.id, updatedAt: r.updated_at, updatedBy: r.updated_by, deleted: r.deleted === 1, data: r.data, seq: r.seq })),
    next: page.length ? page[page.length - 1].seq : since,
    more: all.length > n,
  };
}
