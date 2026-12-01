/*
 * Sync key check (decision #56, replaces the Cloudflare Access login of #50, which needs a credit card on file).
 * The Worker holds one long random key as the secret SYNC_KEY; every client (phone, tablet, web app, extension)
 * sends it as `Authorization: Bearer <key>`. Without SYNC_KEY set every API request is refused (fail closed).
 */

export interface KeyConfig {
  SYNC_KEY?: string;
}

/** Keys shorter than this are refused even if configured, so a typo cannot leave the API nearly open. */
export const MIN_KEY_LENGTH = 32;

async function digest(s: string): Promise<Uint8Array> {
  return new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s)));
}

/** True when the request carries the configured key. Compares hashes in constant time. */
export async function hasValidKey(req: Request, cfg: KeyConfig): Promise<boolean> {
  const expected = cfg.SYNC_KEY ?? "";
  if (expected.length < MIN_KEY_LENGTH) return false;
  const header = req.headers.get("Authorization") ?? "";
  const m = /^Bearer\s+(\S+)$/.exec(header);
  if (!m) return false;
  const [a, b] = await Promise.all([digest(m[1]), digest(expected)]);
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}
