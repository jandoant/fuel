import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { handle, type Env } from "../src/index";
import { MAX_PUSH_ROWS } from "../src/sync";

const KEY = "k".repeat(20) + "0123456789abcdefghij";
const base = env as unknown as Env;
const cfg: Env = { ...base, SYNC_KEY: KEY };

const call = (path: string, init: RequestInit = {}, key: string | null = KEY, e: Env = cfg) =>
  handle(new Request(`https://fuel.example.workers.dev${path}`, {
    ...init,
    headers: { ...(key ? { Authorization: `Bearer ${key}` } : {}), "content-type": "application/json", ...(init.headers ?? {}) },
  }), e);
const pushRows = (rows: unknown[]) => call("/sync/push", { method: "POST", body: JSON.stringify({ rows }) });
const row = (id: string, updatedAt: number, data: object = { name: id }, extra: object = {}) =>
  ({ tbl: "food", id, updatedAt, updatedBy: "phone", deleted: false, data: JSON.stringify(data), ...extra });
const pullAll = async (since = 0) => (await (await call(`/sync/pull?since=${since}`)).json()) as {
  rows: { tbl: string; id: string; updatedAt: number; updatedBy: string; deleted: boolean; data: string; seq: number }[]; next: number; more: boolean;
};

beforeEach(async () => {
  await base.DB.exec("DELETE FROM row");
  await base.DB.exec("UPDATE counter SET floor = 0");
});

describe("sync key", () => {
  it("health needs no key and says whether one is configured", async () => {
    expect(await (await call("/health", {}, null)).json()).toEqual({ ok: true, keyConfigured: true });
    expect(await (await call("/health", {}, null, { ...cfg, SYNC_KEY: undefined })).json()).toEqual({ ok: true, keyConfigured: false });
  });

  it("accepts the right key", async () => expect((await call("/sync/check")).status).toBe(200));

  it("refuses a missing or wrong key", async () => {
    expect((await call("/sync/pull", {}, null)).status).toBe(401);
    expect((await call("/sync/pull", {}, KEY + "x")).status).toBe(401);
    expect((await call("/sync/pull", {}, KEY.slice(1))).status).toBe(401);
    expect((await call("/sync/pull", { headers: { Authorization: KEY } }, null)).status).toBe(401);
  });

  it("refuses everything while no key or a too short key is configured", async () => {
    expect((await call("/sync/pull", {}, KEY, { ...cfg, SYNC_KEY: undefined })).status).toBe(401);
    expect((await call("/sync/pull", {}, "short", { ...cfg, SYNC_KEY: "short" })).status).toBe(401);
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

describe("reset", () => {
  const resetCall = (confirm: unknown, key: string | null = KEY) =>
    call("/sync/reset", { method: "POST", body: JSON.stringify({ confirm }) }, key);

  it("needs the key and the confirmation text", async () => {
    await pushRows([row("a", 1)]);
    expect((await resetCall("delete everything", null)).status).toBe(401);
    expect((await resetCall("yes")).status).toBe(400);
    expect((await pullAll()).rows).toHaveLength(1);
  });

  it("deletes every row and keeps sequence numbers growing", async () => {
    await pushRows([row("a", 1), row("b", 1), row("c", 1)]);
    const before = (await pullAll()).next;
    const r = await resetCall("delete everything");
    expect(r.status).toBe(200);
    expect(await r.json()).toEqual({ deleted: 3, maxSeq: before });
    expect((await pullAll()).rows).toHaveLength(0);
    await pushRows([row("d", 2)]);
    // A client whose cursor is at the old end still gets the new row.
    const after = await pullAll(before);
    expect(after.rows.map((x) => x.id)).toEqual(["d"]);
    expect(after.rows[0].seq).toBeGreaterThan(before);
  });
});
