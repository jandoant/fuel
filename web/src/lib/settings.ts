import { toast } from "sonner";
import { engine } from "./engine";
import { store } from "./store";
import type { Settings, SettingsView } from "./types";

/** Saves a settings change as the synced "setting" row (merged into the current settings). */
export function saveSettings(patch: Partial<Settings>, okText?: string) {
  const cur = engine.query<SettingsView>("settings").settings;
  const c = store.mutate("saveSettings", { settings: { ...cur, ...patch } });
  if (c.error) toast.error(c.error);
  else if (okText) toast(okText);
  return c;
}
