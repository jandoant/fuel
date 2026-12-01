import { useSyncExternalStore } from "react";

/*
 * Hash routes ("#/plan?date=2026-12-01"), so the Worker's static assets need no SPA fallback and old links keep
 * working. Screens read params from the route; navigate() pushes history entries so Back works.
 */

export interface Route { path: string; parts: string[]; params: URLSearchParams }

function read(): Route {
  const raw = location.hash.replace(/^#/, "") || "/";
  const [path, query = ""] = raw.split("?");
  return { path, parts: path.split("/").filter(Boolean), params: new URLSearchParams(query) };
}

let current = read();
const listeners = new Set<() => void>();
window.addEventListener("hashchange", () => {
  current = read();
  listeners.forEach((l) => l());
  window.scrollTo({ top: 0 });
});

export function useRoute(): Route {
  return useSyncExternalStore((l) => { listeners.add(l); return () => listeners.delete(l); }, () => current);
}

let depth = 0;
window.addEventListener("popstate", () => { depth = Math.max(0, depth - 1); });

export function navigate(to: string, replace = false) {
  const hash = "#" + (to.startsWith("/") ? to : "/" + to);
  if (replace) history.replaceState(null, "", hash);
  else { history.pushState(null, "", hash); depth++; }
  current = read();
  listeners.forEach((l) => l());
  if (!replace) window.scrollTo({ top: 0 });
}

export function back(fallback = "/") {
  if (depth > 0) history.back();
  else navigate(fallback, true);
}

export const href = (to: string) => "#" + to;
