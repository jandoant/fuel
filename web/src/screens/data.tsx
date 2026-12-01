import * as React from "react";
import { Check, ExternalLink, FileUp, KeyRound, RefreshCw, Trash2 } from "lucide-react";
import { toast } from "sonner";
import { engine } from "@/lib/engine";
import { MIN_KEY, store, useStore } from "@/lib/store";
import { fmt, timeAgo } from "@/lib/format";
import type { WireRow } from "@/lib/types";
import { Card, Page, ScreenHeader, SectionTitle } from "@/components/fuel";
import { SyncStatus } from "@/components/nav";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";

/*
 * Sync & data (decisions #56–#58): the sync key (kept only in this browser), importing the phone's daily backup, and
 * "Delete all server data". The key itself is created once on /setup.html and stored as the Worker secret.
 */

const LABELS: Record<string, string> = {
  food: "foods", serving_unit: "serving sizes", recipe: "recipes", recipe_ingredient: "recipe ingredients", plan_entry: "plan entries",
  entry_ingredient: "entry ingredients", measurement: "weigh-ins and body values", garmin_energy: "Garmin days", forecast: "forecasts", phase: "phases", meal_slot: "meal slots", setting: "settings",
};

export function DataScreen() {
  const s = useStore((x) => x);
  const [key, setKey] = React.useState("");
  const [checking, setChecking] = React.useState(false);
  const [parsed, setParsed] = React.useState<{ rows: WireRow[]; counts: Record<string, number>; createdAt: number; name: string } | null>(null);
  const [importMsg, setImportMsg] = React.useState<string | null>(null);
  const [busy, setBusy] = React.useState(false);
  const [typed, setTyped] = React.useState("");
  const [delMsg, setDelMsg] = React.useState<string | null>(null);
  const fileRef = React.useRef<HTMLInputElement>(null);
  const hasKey = s.key.length >= MIN_KEY;
  const online = s.connection === "online";

  const saveKey = async () => {
    const k = key.trim();
    if (k.length < MIN_KEY) { toast.error(`The key is at least ${MIN_KEY} characters long.`); return; }
    setChecking(true);
    try {
      const ok = await store.checkKey(k);
      if (!ok) { toast.error("The server doesn't accept this key. Check it on the phone (Settings → Sync)."); return; }
      store.saveKey(k);
      setKey("");
      toast("Key saved in this browser. Syncing…");
    } catch {
      toast.error("Couldn't reach the server. Check the connection.");
    } finally { setChecking(false); }
  };

  const pick = async (f: File) => {
    setImportMsg(null);
    try {
      const text = await f.text();
      const p = engine.parseBackup(text, store.deviceId);
      setParsed({ ...p, name: f.name });
    } catch (e) {
      setParsed(null);
      setImportMsg(`Couldn't read the file: ${e instanceof Error ? e.message : String(e)}`);
    }
  };

  const upload = async () => {
    if (!parsed) return;
    setBusy(true);
    try {
      await store.importRows(parsed.rows, (done, total) => setImportMsg(`Uploaded ${fmt(done)} of ${fmt(total)}…`));
      setImportMsg("Done. Your data is on the server.");
      setParsed(null);
    } catch (e) {
      setImportMsg(`Upload stopped: ${e instanceof Error ? e.message : String(e)}. Try again; rows already uploaded are kept.`);
    } finally { setBusy(false); }
  };

  const del = async () => {
    setBusy(true);
    try {
      await store.resetServer();
      setDelMsg("Done. The server is empty. Reload Fuel in any other open tab or browser.");
      setTyped("");
    } catch (e) {
      setDelMsg(`Nothing was deleted: ${e instanceof Error ? e.message : String(e)}`);
    } finally { setBusy(false); }
  };

  return (
    <Page wide>
      <ScreenHeader title="Sync & data" subtitle="Your data lives on your own Cloudflare Worker" />
      <div className="grid gap-4 lg:grid-cols-2 lg:items-start">
        <div className="flex flex-col gap-4">
          <Card className="flex flex-col gap-3">
            <SectionTitle right={<SyncStatus className="px-0" />}>Sync</SectionTitle>
            <div className="grid grid-cols-3 gap-3 text-[12px] font-semibold text-muted">
              <div><div>Rows here</div><div className="text-[16px] font-extrabold text-ink tnum">{fmt(s.rowCount)}</div></div>
              <div><div>Waiting to upload</div><div className="text-[16px] font-extrabold text-ink tnum">{fmt(s.pendingCount)}</div></div>
              <div><div>Last sync</div><div className="text-[16px] font-extrabold text-ink">{s.lastSyncAt ? timeAgo(s.lastSyncAt) : "—"}</div></div>
            </div>
            {s.lastError && !online && <p className="rounded-[12px] bg-warn-bg px-3 py-2 text-[12px] font-semibold text-warn">{s.lastError}</p>}
            {hasKey && (
              <div className="flex flex-wrap items-center gap-2">
                <span className="flex items-center gap-1.5 text-[13px] font-semibold"><KeyRound className="size-4 text-muted" /> Key saved in this browser ({s.key.slice(0, 4)}…)</span>
                <div className="flex-1" />
                <Button variant="outline" size="sm" onClick={() => store.refresh()}><RefreshCw /> Sync now</Button>
                <Button variant="ghost" size="sm" onClick={() => { store.forgetKey(); toast("Key removed from this browser"); }}>Forget key</Button>
              </div>
            )}
            <div className="grid gap-1.5">
              <Label htmlFor="sync-key">{hasKey ? "Replace sync key" : "Sync key"}</Label>
              <div className="flex gap-2">
                <Input id="sync-key" type="password" autoComplete="off" value={key} onChange={(e) => setKey(e.target.value)} placeholder="Paste the key from the phone" className="font-mono"
                  onKeyDown={(e) => e.key === "Enter" && saveKey()} />
                <Button onClick={saveKey} disabled={checking || !key.trim()}><Check /> Save</Button>
              </div>
              <p className="text-[12px] font-semibold text-muted">The same key as on the phone (Settings → Sync → Copy key). It stays in this browser only; anyone with the key can read and change your data.</p>
            </div>
            <a href="/setup.html" target="_blank" rel="noreferrer" className="flex items-center gap-1.5 text-[13px] font-bold text-accent-text hover:underline">
              First time? Set up the key on the server <ExternalLink className="size-3.5" />
            </a>
          </Card>
          <Card className="flex flex-col gap-2 text-[12px] font-semibold text-muted">
            <SectionTitle>What syncs</SectionTitle>
            <p>Foods, serving sizes, recipes, the meal plan, weigh-ins, Garmin days, phases and meal slots sync with the phone. The web saves its own settings (goal, targets, A/B week) on the server too.</p>
            <p>Health Connect (Google Health) stays on the phone: weigh-ins arrive here once the phone has synced them.</p>
          </Card>
        </div>
        <div className="flex flex-col gap-4">
          <Card className="flex flex-col gap-3">
            <SectionTitle>Import your phone's backup</SectionTitle>
            <p className="text-[13px] font-semibold text-muted">Pick the newest daily backup file from Fuel on your phone (the backup folder you chose in Settings, or Settings → Export). Your foods, recipes, plan, weigh-ins and settings go to the server and show up here. Nothing is deleted, and anything newer on the server stays.</p>
            <input ref={fileRef} type="file" accept="application/json,.json" className="hidden" onChange={(e) => { const f = e.target.files?.[0]; if (f) void pick(f); e.target.value = ""; }} />
            <Button variant="outline" className="self-start" disabled={!hasKey || busy} onClick={() => fileRef.current?.click()}><FileUp /> Choose backup file</Button>
            {!hasKey && <p className="text-[12px] font-semibold text-warn">Save the sync key first.</p>}
            {parsed && (
              <div className="flex flex-col gap-2 rounded-[14px] bg-bg p-3">
                <div className="text-[13px] font-bold">{parsed.name}{parsed.createdAt ? ` · ${new Date(parsed.createdAt).toLocaleString("en-GB")}` : ""}</div>
                <div className="grid grid-cols-2 gap-x-4 gap-y-0.5 text-[12px] font-semibold text-muted">
                  {Object.entries(parsed.counts).filter(([, n]) => n > 0).map(([t, n]) => <span key={t}><b className="text-ink tnum">{fmt(n)}</b> {LABELS[t] ?? t}</span>)}
                </div>
                <Button className="self-start" disabled={busy} onClick={upload}>{busy ? "Uploading…" : `Upload ${fmt(parsed.rows.length)} rows`}</Button>
              </div>
            )}
            {importMsg && <p className="text-[12px] font-semibold">{importMsg}</p>}
          </Card>
          <Card className="flex flex-col gap-3 ring-1 ring-danger/30">
            <SectionTitle>Delete all server data</SectionTitle>
            <p className="text-[13px] font-semibold text-muted">Removes every food, recipe, plan entry and weigh-in from the server and from this browser. Use it right before your phone's first sync, so the phone's data becomes the truth. Your phone keeps everything it has. This can't be undone.</p>
            <div className="flex gap-2">
              <Input value={typed} onChange={(e) => setTyped(e.target.value)} placeholder="Type DELETE to confirm" aria-label="Type DELETE to confirm" />
              <Button variant="destructive" disabled={typed !== "DELETE" || busy || !hasKey} onClick={del}><Trash2 /> {busy ? "Deleting…" : "Delete"}</Button>
            </div>
            {delMsg && <p className="text-[12px] font-semibold">{delMsg}</p>}
          </Card>
        </div>
      </div>
    </Page>
  );
}
