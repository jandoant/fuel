import { engine } from "./engine";
import type { OffItem } from "./types";

/*
 * Open Food Facts from the browser (PRD §4.3). The JSON is fetched here and parsed by the engine with the phone's
 * rules. Search uses search-a-licious first, then the legacy endpoint; hits without energy or macros are completed
 * from the product API (at most 10). The engine ranks the hits (decision #61): duplicates merged, plausible values,
 * products sold in the user's country and the user's own corrections first; hits still missing energy or a macro
 * come back separately in `hidden`, never shown as 0 kcal.
 * Browsers don't let pages set a User-Agent; OFF asks apps to identify themselves, so the app name goes in a query
 * parameter instead (no personal data).
 */

export const FIELDS = "code,product_name,product_name_de,product_name_en,generic_name,brands,nutriments,serving_size,serving_quantity,product_quantity,quantity,countries_tags,unique_scans_n";
const APP = "app_name=Fuel-web&app_version=1.0";

let searchTimes: number[] = [];

export interface OffSearch { items: OffItem[]; hidden: OffItem[]; raw: Record<string, unknown>[] }
interface Ranked { items: OffItem[]; hidden: OffItem[] }

async function getJson(url: string): Promise<unknown> {
  const res = await fetch(url, { headers: { Accept: "application/json" } });
  if (!res.ok) throw new Error(`Open Food Facts: HTTP ${res.status}`);
  return res.json();
}

export async function offProduct(barcode: string, country = "de"): Promise<{ item: OffItem; raw: Record<string, unknown> } | null> {
  const j = (await getJson(`https://world.openfoodfacts.org/api/v2/product/${encodeURIComponent(barcode)}?fields=${FIELDS}&lc=${country}&cc=${country}&${APP}`)) as { status?: unknown; product?: Record<string, unknown> };
  if (!j.product || String(j.status) === "0") return null;
  const item = engine.query<OffItem | null>("offProduct", { product: j.product });
  return item ? { item, raw: j.product } : null;
}

export async function offSearch(q: string, country = "de"): Promise<OffSearch> {
  const now = Date.now();
  searchTimes = searchTimes.filter((t) => now - t < 60_000);
  if (searchTimes.length >= 10) throw new Error("Search limit reached — try again in a minute");
  searchTimes.push(now);
  let raw: Record<string, unknown>[];
  try {
    const j = (await getJson(`https://search.openfoodfacts.org/search?q=${encodeURIComponent(q)}&page_size=20&langs=${country},en&fields=${FIELDS}&${APP}`)) as { hits?: Record<string, unknown>[] };
    raw = j.hits ?? [];
  } catch {
    const j = (await getJson(`https://world.openfoodfacts.org/cgi/search.pl?search_terms=${encodeURIComponent(q)}&search_simple=1&action=process&json=1&page_size=20&fields=${FIELDS}&lc=${country}&cc=${country}&${APP}`)) as { products?: Record<string, unknown>[] };
    raw = j.products ?? [];
  }
  const first = engine.query<Ranked>("offSearch", { hits: raw });
  const missing = first.hidden.slice(0, 10);
  const full = await Promise.all(missing.map((i) => offProduct(i.barcode, country).catch(() => null)));
  const better = new Map(full.filter((f) => f?.item.complete).map((f) => [f!.item.barcode, f!.raw]));
  if (better.size) raw = raw.map((r) => better.get(String(r.code)) ?? r);
  const ranked = better.size ? engine.query<Ranked>("offSearch", { hits: raw }) : first;
  return { ...ranked, raw };
}
