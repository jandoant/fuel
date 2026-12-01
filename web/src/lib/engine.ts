import type { Change, WireRow } from "./types";

/**
 * Thin typed wrapper around the Kotlin engine. It holds every synced row in WebAssembly memory and answers queries
 * synchronously once loaded; all nutrition and energy maths happens there (decision #59).
 */
type EngineModule = typeof import("fuel-engine");

let mod: EngineModule | null = null;

export class EngineError extends Error {}

function parse<T>(text: string): T {
  const v = JSON.parse(text);
  if (v && typeof v === "object" && !Array.isArray(v) && typeof v.error === "string" && Object.keys(v).length === 1) throw new EngineError(v.error);
  return v as T;
}

export async function loadEngine(): Promise<void> {
  if (mod) return;
  mod = await import("fuel-engine");
}

function m(): EngineModule {
  if (!mod) throw new EngineError("Engine not loaded");
  return mod;
}

export const engine = {
  get loaded() { return mod != null; },
  apply(rows: WireRow[]) { if (rows.length) parse(m().fuelApply(JSON.stringify(rows))); },
  reset() { parse(m().fuelReset()); },
  setToday(date: string) { parse(m().fuelSetToday(date)); },
  query<T>(name: string, args: object = {}): T { return parse<T>(m().fuelQuery(name, JSON.stringify(args))); },
  mutate(name: string, args: object, now: number): Change {
    const text = m().fuelMutate(name, JSON.stringify(args), now);
    const v = JSON.parse(text);
    if (v.drafts === undefined) return { drafts: [], id: null, ids: [], error: v.error ?? "Something went wrong" };
    return v as Change;
  },
  parseBackup(text: string, deviceId: string): { rows: WireRow[]; counts: Record<string, number>; createdAt: number } {
    return parse(m().fuelParseBackup(text, deviceId));
  },
};
