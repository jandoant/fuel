import { env } from "cloudflare:workers";
import { beforeAll, beforeEach, describe, expect, it } from "vitest";
import { resetKeyCache } from "../src/auth";
import { backup } from "../src/backup";
import { handle, type Env } from "../src/index";
import { MAX_PUSH_ROWS } from "../src/sync";

const TEAM = "fuel-test.cloudflareaccess.com";
const AUD = "test-aud";
const base = env as unknown as Env;
const cfg: Env = { ...base, ACCESS_TEAM_DOMAIN: TEAM, ACCESS_AUD: AUD };

let keyPair: CryptoKeyPair;
let jwk: JsonWebKey;
const certs: typeof fetch = async () => new Response(JSON.stringify({ keys: [{ ...jwk, kid: "k1", alg: "RS256", use: "sig" }] }));

const b64url = (b: Uint8Array | string) =>
  btoa(typeof b === "string" ? b : String.fromCharCode(...b)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

async function token(claims: Record<string, unknown>, kid = "k1"): Promise<string> {
  const head = b64url(JSON.stringify({ alg: "RS256", kid, typ: "JWT" }));
  const body = b64url(JSON.stringify({ aud: [AUD], iss: `https://${TEAM}`, exp: Math.floor(Date.now() / 1000) + 600, ...claims }));
  const sig = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", keyPair.privateKey, new TextEncoder().encode(`${head}.${body}`)));
  return `${head}.${body}.${b64url(sig)}`;
}

let auth: string;
const call = (path: string, init: RequestInit = {}, jwt: string | null = auth, e: Env = cfg) =>
  handle(new Request(`https://fuel.example.workers.dev${path}`, {
    ...init,
    headers: { ...(jwt ? { "Cf-Access-Jwt-Assertion": jwt } : {}), "content-type": "application/json", ...(init.headers ?? {}) },
  }), e, certs);
const pushRows = (rows: unknown[]) => call("/sync/push", { method: "POST", body: JSON.stringify({ rows }) });
const row = (id: string, updatedAt: number, data: object = { name: id }, extra: object = {}) =>
  ({ tbl: "food", id, updatedAt, updatedBy: "phone", deleted: false, data: JSON.stringify(data), ...extra });
const pullAll = async (since = 0) => (await (await call(`/sync/pull?since=${since}`)).json()) as {
  rows: { tbl: string; id: string; updatedAt: number; updatedBy: string; deleted: boolean; data: string; seq: number }[]; next: number; more: boolean;
};

beforeAll(async () => {
  keyPair = (await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" }, true, ["sign", "verify"],
  )) as CryptoKeyPair;
  jwk = (await crypto.subtle.exportKey("jwk", keyPair.publicKey)) as JsonWebKey;
  auth = await token({ email: "jan@example.org" });
});

beforeEach(async () => {
  resetKeyCache();
  await base.DB.exec("DELETE FROM row");
});

describe("Access", () => {
  it("health needs no login", async () => expect((await call("/health", {}, null)).status).toBe(200));

  it("refuses requests without a token", async () => expect((await call("/sync/pull", {}, null)).status).toBe(401));

  it("refuses everything while Access is not configured", async () =>
    expect((await call("/sync/pull", {}, auth, { ...cfg, ACCESS_AUD: "" })).status).toBe(401));

  it("accepts a browser login and a device service token", async () => {
    expect(await (await call("/whoami")).json()).toEqual({ subject: "jan@example.org", kind: "user" });
    const device = await token({ common_name: "abc.access" });
    expect(await (await call("/whoami", {}, device)).json()).toEqual({ subject: "abc.access", kind: "service" });
  });

  it("refuses wrong audience, expired tokens, unknown keys and bad signatures", async () => {
    for (const bad of [
      await token({ email: "x", aud: ["other"] }),
      await token({ email: "x", exp: 1 }),
      await token({ email: "x", iss: "https://evil.example" }),
      await token({ email: "x" }, "unknown-kid"),
      auth.slice(0, -4) + "AAAA",
    ]) expect((await call("/whoami", {}, bad)).status).toBe(401);
  });
});

describe("sync", () => {
  it("pushes and pulls rows with increasing sequence numbers", async () => {
    const r = await (await pushRows([row("a", 10), row("b", 11)])).json();
    expect(r).toEqual({ accepted: 2, maxSeq: 2 });
    const p = await pullAll();
    expect(p.rows.map((x) => [x.id, x.seq])).toEqual([["a", 1], ["b", 2]]);
    expect(p.next).toBe(2);
    expect((await pullAll(2)).rows).toEqual([]);
  });

  it("newest updatedAt wins, older pushes are ignored", async () => {
    await pushRows([row("a", 20, { name: "new" })]);
    await pushRows([row("a", 10, { name: "old" })]);
    const p = await pullAll();
    expect(JSON.parse(p.rows[0].data)).toEqual({ name: "new" });
    await pushRows([row("a", 30, { name: "newer" })]);
    const q = await pullAll(p.next);
    expect(q.rows.map((x) => JSON.parse(x.data).name)).toEqual(["newer"]);
  });

  it("equal stamps are decided by device id", async () => {
    await pushRows([row("a", 10, { by: "phone" })]);
    await pushRows([row("a", 10, { by: "web" }, { updatedBy: "web" })]);
    await pushRows([row("a", 10, { by: "alpha" }, { updatedBy: "alpha" })]);
    expect(JSON.parse((await pullAll()).rows[0].data)).toEqual({ by: "web" });
  });

  it("tombstones travel like rows", async () => {
    await pushRows([row("a", 10)]);
    await pushRows([{ tbl: "food", id: "a", updatedAt: 11, updatedBy: "phone", deleted: true }]);
    const p = await pullAll();
    expect(p.rows[0]).toMatchObject({ id: "a", deleted: true, data: "{}" });
  });

  it("a frozen check-in keeps its first version", async () => {
    await pushRows([{ tbl: "checkin", id: "2026-11-29", updatedAt: 10, updatedBy: "phone", deleted: false, data: '{"target":2400}' }]);
    await pushRows([{ tbl: "checkin", id: "2026-11-29", updatedAt: 99, updatedBy: "tablet", deleted: false, data: '{"target":2500}' }]);
    expect(JSON.parse((await pullAll()).rows[0].data)).toEqual({ target: 2400 });
  });

  it("pages through large pulls", async () => {
    const rows = Array.from({ length: 450 }, (_, i) => row(`f${i}`, i + 1));
    await pushRows(rows);
    const page = await (await call("/sync/pull?since=0&limit=200")).json() as Awaited<ReturnType<typeof pullAll>>;
    expect(page.rows.length).toBe(200);
    expect(page.more).toBe(true);
    const rest = await (await call(`/sync/pull?since=${page.next}&limit=1000`)).json() as Awaited<ReturnType<typeof pullAll>>;
    expect(rest.rows.length).toBe(250);
    expect(rest.more).toBe(false);
  });

  it("rejects bad input", async () => {
    const bad = [
      [row("a", 1, {}, { tbl: "users" })],
      [row("", 1)],
      [row("a", -1)],
      [{ ...row("a", 1), data: "not json" }],
      Array.from({ length: MAX_PUSH_ROWS + 1 }, (_, i) => row(`x${i}`, 1)),
    ];
    for (const rows of bad) expect((await pushRows(rows)).status).toBe(400);
    expect((await call("/sync/push", { method: "POST", body: "nope" })).status).toBe(400);
  });

  it("clamps stamps from a clock far in the future", async () => {
    await pushRows([row("a", Date.now() + 365 * 86_400_000)]);
    expect((await pullAll()).rows[0].updatedAt).toBeLessThan(Date.now() + 2 * 86_400_000);
  });
});

describe("backup", () => {
  it("writes all rows to R2 and keeps the newest files", async () => {
    await pushRows([row("a", 1), row("b", 2)]);
    const bucket = base.BACKUPS!;
    for (const d of ["2026-11-01", "2026-11-02", "2026-11-03"]) await backup(base.DB, bucket, 2, new Date(`${d}T03:15:00Z`));
    const keys = (await bucket.list({ prefix: "backups/" })).objects.map((o) => o.key).sort();
    expect(keys).toEqual(["backups/fuel-rows-2026-11-02.json", "backups/fuel-rows-2026-11-03.json"]);
    const doc = await (await bucket.get(keys[1]))!.json() as { rows: unknown[] };
    expect(doc.rows.length).toBe(2);
  });
});
