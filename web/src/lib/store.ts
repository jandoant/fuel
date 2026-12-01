import { useMemo, useSyncExternalStore } from "react";
import { engine, loadEngine } from "./engine";
import { isoDate } from "./format";
import type { Change, Draft, WireRow } from "./types";

/*
 * The browser's copy of all rows and the sync loop (same protocol and local-storage keys as the first web app,
 * decisions #56–#58). Changes are applied at once and queued; the queue stays in local storage until the server has
 * it, so a reload or a lost connection loses nothing. The full history is pulled on every page load.
 */

export type Connection = "loading" | "online" | "offline" | "keyRejected" | "noKey";

export const KEY = "fuel.syncKey";
const DEVICE = "fuel.deviceId";
const PENDING = "fuel.pending";
export const MIN_KEY = 32;
const MAX_PUSH = 500;

function storageGet(k: string): string | null {
  try { return localStorage.getItem(k); } catch { return null; }
}
function storageSet(k: string, v: string | null) {
  try { if (v == null) localStorage.removeItem(k); else localStorage.setItem(k, v); } catch { /* private mode */ }
}

function newDeviceId(): string {
  // UUIDv7-like: time-ordered, like the phone's ids.
  const ms = Date.now().toString(16).padStart(12, "0");
  const r = crypto.getRandomValues(new Uint8Array(10));
  const h = Array.from(r, (b) => b.toString(16).padStart(2, "0")).join("");
  return `${ms.slice(0, 8)}-${ms.slice(8)}-7${h.slice(0, 3)}-${((parseInt(h[3], 16) & 3) | 8).toString(16)}${h.slice(4, 7)}-${h.slice(7, 19)}`;
}

export class SyncError extends Error {
  constructor(public status: number, message: string) { super(message); }
}

export interface StoreState {
  ready: boolean;
  engineError: string | null;
  version: number;
  today: string;
  key: string;
  connection: Connection;
  lastError: string | null;
  pendingCount: number;
  lastSyncAt: number | null;
  rowCount: number;
}

type Listener = () => void;

class Store {
  state: StoreState;
  private listeners = new Set<Listener>();
  readonly deviceId: string;
  private cursor = 0;
  private lastStamp = 0;
  private maxStamp = 0;
  private pending = new Map<string, WireRow>();
  private busy: Promise<void> = Promise.resolve();
  private timer: ReturnType<typeof setTimeout> | null = null;
  private base = "";

  constructor() {
    const key = storageGet(KEY) ?? "";
    this.deviceId = storageGet(DEVICE) || newDeviceId();
    storageSet(DEVICE, this.deviceId);
    this.state = {
      ready: false, engineError: null, version: 0, today: isoDate(new Date()), key,
      connection: key.length >= MIN_KEY ? "loading" : "noKey", lastError: null, pendingCount: 0, lastSyncAt: null, rowCount: 0,
    };
  }

  subscribe = (l: Listener) => { this.listeners.add(l); return () => this.listeners.delete(l); };
  getState = () => this.state;

  private set(patch: Partial<StoreState>) {
    this.state = { ...this.state, ...patch };
    this.listeners.forEach((l) => l());
  }

  async start(base = "") {
    this.base = base;
    try {
      await loadEngine();
    } catch (e) {
      this.set({ engineError: e instanceof Error ? e.message : String(e) });
      return;
    }
    engine.setToday(this.state.today);
    this.pending = new Map(this.loadPending().map((r) => [`${r.tbl}/${r.id}`, r]));
    this.applyRows([...this.pending.values()]);
    this.set({ ready: true, pendingCount: this.pending.size });
    // The date changes at midnight and while the tab sleeps.
    setInterval(() => this.checkDay(), 60_000);
    document.addEventListener("visibilitychange", () => {
      if (document.visibilityState === "visible") { this.checkDay(); this.syncSoon(0); }
    });
    window.addEventListener("online", () => this.syncSoon(0));
    this.syncSoon(0);
  }

  private checkDay() {
    const t = isoDate(new Date());
    if (t !== this.state.today) {
      engine.setToday(t);
      this.set({ today: t, version: this.state.version + 1 });
    }
  }

  private applyRows(rows: WireRow[]) {
    if (!rows.length) return;
    engine.apply(rows);
    for (const r of rows) if (r.updatedAt > this.maxStamp) this.maxStamp = r.updatedAt;
    this.set({ version: this.state.version + 1, rowCount: this.state.rowCount + rows.length });
  }

  saveKey(key: string) {
    const k = key.trim();
    storageSet(KEY, k);
    this.set({ key: k, connection: k.length >= MIN_KEY ? "loading" : "noKey", lastError: null });
    this.syncSoon(0);
  }

  forgetKey() {
    storageSet(KEY, null);
    this.set({ key: "", connection: "noKey" });
  }

  refresh() { this.syncSoon(0); }

  private syncSoon(ms: number) {
    if (this.timer) clearTimeout(this.timer);
    this.timer = setTimeout(() => this.locked(() => this.syncOnce()), ms);
  }

  private locked<T>(fn: () => Promise<T>): Promise<T> {
    const run = this.busy.then(fn, fn);
    this.busy = run.then(() => undefined, () => undefined);
    return run;
  }

  /** Applies a change now and queues its rows for the server. Returns the change for its ids. */
  write(change: Change): Change {
    if (change.error || change.drafts.length === 0) return change;
    const base = this.nextStamp(change.drafts.length);
    const rows: WireRow[] = change.drafts.map((d: Draft, i) => ({
      tbl: d.tbl, id: d.id, updatedAt: base + i, updatedBy: this.deviceId, deleted: d.data == null,
      data: d.data == null ? "{}" : JSON.stringify(d.data),
    }));
    this.applyRows(rows);
    for (const r of rows) this.pending.set(`${r.tbl}/${r.id}`, r);
    this.savePending();
    void this.locked(() => this.pushPending().catch((e) => this.fail(e)));
    return change;
  }

  /** Runs an engine change and writes it. */
  mutate(name: string, args: object): Change {
    const c = engine.mutate(name, args, Date.now());
    return this.write(c);
  }

  /** Uploads a backup's rows in pages; reports progress. */
  importRows(rows: WireRow[], progress: (done: number, total: number) => void): Promise<void> {
    return this.locked(async () => {
      let done = 0;
      for (let i = 0; i < rows.length; i += MAX_PUSH) {
        const chunk = rows.slice(i, i + MAX_PUSH);
        await this.api("POST", "/sync/push", { rows: chunk });
        done += chunk.length;
        progress(done, rows.length);
      }
      await this.pullAll();
    });
  }

  /** "Delete all server data" (decision #58): empties the server and this browser's copy, queued changes included. */
  resetServer(): Promise<void> {
    return this.locked(async () => {
      await this.api("POST", "/sync/reset", { confirm: "delete everything" });
      this.pending.clear();
      this.savePending();
      engine.reset();
      this.cursor = 0;
      this.lastStamp = 0;
      this.maxStamp = 0;
      this.set({ version: this.state.version + 1, rowCount: 0 });
    });
  }

  async checkKey(key: string): Promise<boolean> {
    const res = await fetch(`${this.base}/sync/check`, { headers: { Authorization: `Bearer ${key.trim()}` } });
    return res.ok;
  }

  async health(): Promise<{ ok: boolean; keyConfigured: boolean } | null> {
    try { return await (await fetch(`${this.base}/health`)).json(); } catch { return null; }
  }

  private async syncOnce() {
    if (this.state.key.length < MIN_KEY) { this.set({ connection: "noKey" }); return; }
    try {
      await this.pushPending();
      await this.pullAll();
      this.set({ connection: "online", lastError: null, lastSyncAt: Date.now() });
    } catch (e) {
      this.fail(e);
    } finally {
      this.syncSoon(this.state.connection === "online" ? 30_000 : 15_000);
    }
  }

  private fail(e: unknown) {
    if (e instanceof SyncError && e.status === 401) this.set({ connection: "keyRejected", lastError: e.message });
    else this.set({ connection: "offline", lastError: e instanceof Error ? e.message : "No connection" });
  }

  private async pullAll() {
    let more = true;
    while (more) {
      const page = await this.api<{ rows: WireRow[]; next: number; more: boolean }>("GET", `/sync/pull?since=${this.cursor}`);
      this.applyRows(page.rows);
      this.cursor = page.next;
      more = page.more && page.rows.length > 0;
    }
  }

  private async pushPending() {
    while (this.pending.size > 0) {
      const batch = [...this.pending.values()].slice(0, MAX_PUSH);
      await this.api("POST", "/sync/push", { rows: batch });
      // Only drop what was sent; a newer change to the same row made meanwhile stays queued.
      for (const r of batch) {
        const k = `${r.tbl}/${r.id}`;
        if (this.pending.get(k)?.updatedAt === r.updatedAt) this.pending.delete(k);
      }
      this.savePending();
    }
  }

  private async api<T = unknown>(method: "GET" | "POST", path: string, body?: unknown): Promise<T> {
    const res = await fetch(`${this.base}${path}`, {
      method,
      headers: { Authorization: `Bearer ${this.state.key}`, ...(body ? { "content-type": "application/json" } : {}) },
      body: body ? JSON.stringify(body) : undefined,
    });
    const text = await res.text();
    if (res.status === 401) throw new SyncError(401, "The server doesn't accept this sync key.");
    if (!res.ok) throw new SyncError(res.status, `Server answered ${res.status}: ${text.slice(0, 160)}`);
    return JSON.parse(text) as T;
  }

  /** Hybrid clock: never behind wall time, always after every stamp seen, so this browser's change wins. */
  private nextStamp(count: number): number {
    const s = Math.max(Date.now(), this.maxStamp + 1, this.lastStamp + 1);
    this.lastStamp = s + count - 1;
    return s;
  }

  private savePending() {
    this.set({ pendingCount: this.pending.size });
    storageSet(PENDING, this.pending.size ? JSON.stringify([...this.pending.values()]) : null);
  }

  private loadPending(): WireRow[] {
    try { return JSON.parse(storageGet(PENDING) ?? "[]") as WireRow[]; } catch { return []; }
  }
}

export const store = new Store();

export function useStore<T>(select: (s: StoreState) => T): T {
  return useSyncExternalStore(store.subscribe, () => select(store.getState()));
}

/** An engine query, recomputed whenever rows or the date change. */
export function useQuery<T>(name: string, args: object = {}): T {
  const version = useStore((s) => s.version);
  const key = JSON.stringify(args);
  return useMemo(() => engine.query<T>(name, JSON.parse(key)), [name, key, version]);
}
