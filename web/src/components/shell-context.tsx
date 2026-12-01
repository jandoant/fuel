import * as React from "react";
import type { PortionDraft } from "@/lib/types";

/** Where "Add food" sends what is picked: a plan day + slot, an existing entry, or a recipe template. */
export type AddTarget =
  | { kind: "plan"; date: string; slotId: string }
  | { kind: "entry"; entryId: string; date: string; title: string }
  | { kind: "recipe"; recipeId: string; title: string }
  | { kind: "pick"; title: string; onPick: (p: PortionDraft) => void };

export interface ShellApi {
  wide: boolean;
  openNav: () => void;
  openAddFood: (target: AddTarget, opts?: { voice?: boolean }) => void;
}

export const ShellContext = React.createContext<ShellApi>({ wide: false, openNav: () => {}, openAddFood: () => {} });
export const useShell = () => React.useContext(ShellContext);

export function useMediaQuery(q: string): boolean {
  const get = () => typeof window !== "undefined" && window.matchMedia(q).matches;
  const [v, setV] = React.useState(get);
  React.useEffect(() => {
    const m = window.matchMedia(q);
    const on = () => setV(m.matches);
    m.addEventListener("change", on);
    return () => m.removeEventListener("change", on);
  }, [q]);
  return v;
}
