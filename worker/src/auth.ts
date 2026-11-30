/*
 * Cloudflare Access check (decision #50). Access sits in front of the whole workers.dev address: the browser logs
 * in with a one-time PIN, each Android device sends a service token. Either way Access adds a signed JWT in
 * `Cf-Access-Jwt-Assertion`; the Worker verifies it so that a request that somehow bypasses Access is refused.
 * Without ACCESS_TEAM_DOMAIN and ACCESS_AUD configured every API request is refused (fail closed).
 */

export interface AccessConfig {
  ACCESS_TEAM_DOMAIN: string;
  ACCESS_AUD: string;
}

export interface Identity {
  /** Email for a browser login, the service token's client id for a device. */
  subject: string;
  kind: "user" | "service";
}

type Jwk = JsonWebKey & { kid: string };
let cachedKeys: { domain: string; at: number; keys: Jwk[] } | null = null;
const KEY_TTL_MS = 60 * 60 * 1000;

async function keys(domain: string, fetcher: typeof fetch): Promise<Jwk[]> {
  if (cachedKeys && cachedKeys.domain === domain && Date.now() - cachedKeys.at < KEY_TTL_MS) return cachedKeys.keys;
  const res = await fetcher(`https://${domain}/cdn-cgi/access/certs`);
  if (!res.ok) throw new Error(`certs ${res.status}`);
  const body = (await res.json()) as { keys: Jwk[] };
  cachedKeys = { domain, at: Date.now(), keys: body.keys };
  return body.keys;
}

function b64urlDecode(s: string): Uint8Array {
  const pad = s.length % 4 === 0 ? "" : "=".repeat(4 - (s.length % 4));
  const bin = atob(s.replace(/-/g, "+").replace(/_/g, "/") + pad);
  return Uint8Array.from(bin, (c) => c.charCodeAt(0));
}

/** Returns who is calling, or null when the request does not carry a valid Access token. */
export async function verifyAccess(req: Request, cfg: AccessConfig, fetcher: typeof fetch = fetch, now = Date.now()): Promise<Identity | null> {
  if (!cfg.ACCESS_TEAM_DOMAIN || !cfg.ACCESS_AUD) return null;
  const token = req.headers.get("Cf-Access-Jwt-Assertion");
  if (!token) return null;
  const parts = token.split(".");
  if (parts.length !== 3) return null;
  try {
    const header = JSON.parse(new TextDecoder().decode(b64urlDecode(parts[0]))) as { kid?: string; alg?: string };
    if (header.alg !== "RS256") return null;
    const jwk = (await keys(cfg.ACCESS_TEAM_DOMAIN, fetcher)).find((k) => k.kid === header.kid);
    if (!jwk) return null;
    const key = await crypto.subtle.importKey("jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
    const ok = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, b64urlDecode(parts[2]), new TextEncoder().encode(`${parts[0]}.${parts[1]}`));
    if (!ok) return null;
    const claims = JSON.parse(new TextDecoder().decode(b64urlDecode(parts[1]))) as {
      aud?: string | string[]; exp?: number; iss?: string; email?: string; common_name?: string;
    };
    const aud = Array.isArray(claims.aud) ? claims.aud : [claims.aud];
    if (!aud.includes(cfg.ACCESS_AUD)) return null;
    if (!claims.exp || claims.exp * 1000 < now) return null;
    if (claims.iss !== `https://${cfg.ACCESS_TEAM_DOMAIN}`) return null;
    if (claims.email) return { subject: claims.email, kind: "user" };
    if (claims.common_name) return { subject: claims.common_name, kind: "service" };
    return null;
  } catch {
    return null;
  }
}

/** For tests: forget the cached signing keys. */
export function resetKeyCache(): void {
  cachedKeys = null;
}
