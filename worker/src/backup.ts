/** Nightly JSON backup of the whole row store into R2 (decision #45); keeps BACKUP_KEEP_DAYS files. */
export async function backup(db: D1Database, bucket: R2Bucket | undefined, keepDays: number, now = new Date()): Promise<string | null> {
  if (!bucket) return null;
  const rows = await db.prepare("SELECT tbl, id, updated_at, updated_by, deleted, seq, data FROM row ORDER BY seq").all();
  const key = `backups/fuel-rows-${now.toISOString().slice(0, 10)}.json`;
  await bucket.put(key, JSON.stringify({ format: 1, createdAt: now.getTime(), rows: rows.results }), {
    httpMetadata: { contentType: "application/json" },
  });
  const listed = await bucket.list({ prefix: "backups/" });
  const old = listed.objects.map((o) => o.key).sort().reverse().slice(Math.max(1, keepDays));
  if (old.length) await bucket.delete(old);
  return key;
}
