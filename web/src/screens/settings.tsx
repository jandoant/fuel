import * as React from "react";
import { navigate, useRoute } from "@/lib/router";
import { useQuery, useStore } from "@/lib/store";
import { fmt, longDate, shortDate, weekday } from "@/lib/format";
import { saveSettings } from "@/lib/settings";
import { cn } from "@/lib/utils";
import type { Activity, Energy, SettingsView, Sex, Starting } from "@/lib/types";
import { Card, Page, Pill, ScreenHeader, SectionTitle } from "@/components/fuel";
import { mutate } from "@/components/entry";
import { NumberField } from "@/components/number-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Switch } from "@/components/ui/switch";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";

/* Settings (PRD §7.15, Settings.dc.html) without Health Connect, which only exists on the phone. */

const COUNTRIES = [["de", "Germany"], ["at", "Austria"], ["ch", "Switzerland"], ["fr", "France"], ["nl", "Netherlands"], ["uk", "United Kingdom"], ["us", "United States"], ["world", "World"]];

function Row({ title, sub, children }: { title: string; sub?: React.ReactNode; children: React.ReactNode }) {
  return (
    <div className="flex items-center gap-3 border-t border-line-2 py-3 first:border-t-0">
      <div className="min-w-0 flex-1"><div className="text-[14px] font-bold">{title}</div>{sub && <div className="text-[12px] font-semibold text-muted">{sub}</div>}</div>
      <div className="flex shrink-0 items-center gap-2">{children}</div>
    </div>
  );
}

export function SettingsScreen() {
  const v = useQuery<SettingsView>("settings");
  const today = useStore((s) => s.today);
  const s = v.settings;
  const [pickStart, setPickStart] = React.useState(false);
  const [fresh, setFresh] = React.useState(false);
  const extra = v.slots.find((x) => x.isExtra);
  const fixed = v.slots.filter((x) => !x.isExtra).sort((a, b) => a.order - b.order);
  const after = extra ? fixed.filter((f) => f.order < extra.order).at(-1)?.id ?? null : null;
  const [extraName, setExtraName] = React.useState(extra?.name ?? "Pre-workout");
  const tracking = v.phases.filter((p) => !p.scaleHistoryOnly);
  const history = v.phases.find((p) => p.scaleHistoryOnly);
  return (
    <Page wide>
      <ScreenHeader title="Settings" subtitle={v.fromServer ? "Saved on the server, shared by your browsers" : "Defaults — change anything to save it"} />
      <div className="grid gap-4 lg:grid-cols-2 lg:items-start">
        <div className="flex flex-col gap-4">
          <Card>
            <SectionTitle>Tracking phase</SectionTitle>
            <div className="flex items-center justify-between gap-3">
              <div><div className="text-[12px] font-semibold text-muted">Current phase since</div><div className="text-[15px] font-extrabold">{longDate(v.phase.start)} · {v.phase.name}</div></div>
              {!v.virtualPhase && <Button variant="outline" size="sm" onClick={() => setPickStart(true)}>Change</Button>}
            </div>
            <p className="mt-2 text-[12px] font-semibold text-muted">The model (trend, maintenance, targets, check-ins) only uses food logs and weigh-ins from this date on. Older data is kept and stays visible in Body, Trends and Calendar.</p>
            {v.virtualPhase && <p className="mt-2 rounded-[12px] bg-warn-bg px-3 py-2 text-[12px] font-semibold text-warn">No phase has synced from the phone yet. Start one here, or open the app on the phone to sync it.</p>}
            <Row title="Starting maintenance" sub="Seeds the phase; check-ins adapt it from then on">
              <NumberField value={v.phase.startingMaintenance} digits={0} min={1000} max={6000} label="Starting maintenance kcal"
                onCommit={(k) => k != null && mutate("setStartingMaintenance", { phaseId: v.phase.id, kcal: k }, "Starting maintenance saved")} />
              <span className="text-[12px] font-semibold text-muted">kcal</span>
            </Row>
            <div className="flex flex-wrap gap-2 pt-1">
              <Button variant="outline" onClick={() => setFresh(true)}>Start fresh from today</Button>
              <Button variant="ghost" onClick={() => navigate("/starting")}>Estimate starting calories</Button>
            </div>
            {(tracking.length > 1 || history) && (
              <div className="mt-4">
                <div className="mb-1 text-[11px] font-extrabold uppercase tracking-wide text-subtle">Previous phases</div>
                {tracking.filter((p) => p.id !== v.phase.id).map((p) => (
                  <div key={p.id} className="flex justify-between py-1 text-[13px]"><span className="font-semibold">{p.name}</span><span className="text-muted">{shortDate(p.start)} – {p.end ? shortDate(p.end) : "now"}</span></div>
                ))}
                {history && <div className="flex justify-between py-1 text-[13px]"><span className="font-semibold">Scale history only</span><span className="text-muted">{shortDate(history.start)} – {history.end ? shortDate(history.end) : ""}</span></div>}
              </div>
            )}
          </Card>
          <Card>
            <SectionTitle>Adaptive model</SectionTitle>
            <Row title="This week is" sub={`Targets change at the check-in on the Sunday that ends a B week. Next: ${weekday(v.nextCheckIn)} ${shortDate(v.nextCheckIn)}.`}>
              {(["A", "B"] as const).map((t) => <Pill key={t} active={v.weekType === t} onClick={() => mutate("setWeekType", { date: today, type: t })}>{t} week</Pill>)}
            </Row>
            <Row title="Max target change per check-in">
              <NumberField value={s.maxChangePerCheckInKcal} digits={0} min={50} max={500} label="Max target change per check-in" onCommit={(x) => x != null && saveSettings({ maxChangePerCheckInKcal: x })} />
              <span className="text-[12px] font-semibold text-muted">kcal</span>
            </Row>
            <Row title="Calorie floor">
              <NumberField value={s.calorieFloorKcal} digits={0} min={1000} max={4000} label="Calorie floor" onCommit={(x) => x != null && saveSettings({ calorieFloorKcal: x })} />
              <span className="text-[12px] font-semibold text-muted">kcal</span>
            </Row>
          </Card>
        </div>
        <div className="flex flex-col gap-4">
          <Card>
            <SectionTitle>Meal plan</SectionTitle>
            <p className="text-[12px] font-semibold text-muted">Breakfast, Lunch, Dinner and Snacks are fixed. One optional extra slot can be added.</p>
            <Row title="Extra meal slot" sub="Shown on Today and in the plan when on">
              <Switch checked={!!extra?.enabled} onCheckedChange={(on) => mutate("configureExtraSlot", { enabled: on, name: extraName, afterSlotId: after })} />
            </Row>
            {extra?.enabled && (
              <div className="flex flex-col gap-2">
                <div className="flex gap-2">
                  <Input value={extraName} onChange={(e) => setExtraName(e.target.value)} aria-label="Extra slot name" />
                  <Button variant="outline" onClick={() => mutate("configureExtraSlot", { enabled: true, name: extraName, afterSlotId: after }, "Saved")}>Save</Button>
                </div>
                <div className="text-[12px] font-semibold text-muted">Position</div>
                <div className="flex flex-wrap gap-1.5">
                  <Pill active={after == null} onClick={() => mutate("configureExtraSlot", { enabled: true, name: extraName, afterSlotId: null })}>First</Pill>
                  {fixed.map((f) => <Pill key={f.id} active={after === f.id} onClick={() => mutate("configureExtraSlot", { enabled: true, name: extraName, afterSlotId: f.id })}>After {f.name}</Pill>)}
                </div>
              </div>
            )}
          </Card>
          <Card>
            <SectionTitle>Data sources</SectionTitle>
            <p className="text-[12px] font-semibold text-muted">Weigh-ins and Garmin energy come from Health Connect on the phone and sync here. The web app shows them but can't read Google Health itself.</p>
            <Row title="Garmin calibration" sub="Compare Garmin energy with your real expenditure (display only)">
              <Switch checked={s.garminCalibration} onCheckedChange={(on) => saveSettings({ garminCalibration: on })} />
            </Row>
            <Row title="Open Food Facts country" sub="Used for search results and product names">
              <Select value={s.offCountry || "de"} onValueChange={(c) => saveSettings({ offCountry: c })}>
                <SelectTrigger size="sm" className="w-[150px]"><SelectValue /></SelectTrigger>
                <SelectContent>{COUNTRIES.map(([c, n]) => <SelectItem key={c} value={c}>{n}</SelectItem>)}</SelectContent>
              </Select>
            </Row>
          </Card>
          <Card>
            <SectionTitle>General</SectionTitle>
            <Row title="Units"><span className="text-[13px] font-semibold text-muted">kg · kcal · g</span></Row>
            <Row title="Sync, backup import and server data"><Button variant="outline" size="sm" onClick={() => navigate("/data")}>Open</Button></Row>
            <div className="border-t border-line-2 pt-3 text-[12px] font-semibold text-muted">
              <p><b className="text-ink">About</b> · Fuel web · personal app. Your data lives on your own Cloudflare Worker.</p>
              <p className="mt-1">Food data from Open Food Facts (openfoodfacts.org), available under the Open Database License (ODbL); product images and texts under CC BY-SA.</p>
              <p className="mt-1">Manrope font © The Manrope Project Authors, SIL Open Font License 1.1. UI components from shadcn/ui (MIT).</p>
            </div>
          </Card>
        </div>
      </div>
      {pickStart && <PhaseStartDialog phaseId={v.phase.id} start={v.phase.start} today={today} onClose={() => setPickStart(false)} />}
      {fresh && (
        <Dialog open onOpenChange={(o) => !o && setFresh(false)}>
          <DialogContent>
            <DialogHeader><DialogTitle>Start fresh from today?</DialogTitle>
              <DialogDescription>Start a new phase today? Next, a short questionnaire estimates your starting calories (or skip it and keep the current estimate). Maintenance then adapts again at the check-ins. Nothing gets deleted.</DialogDescription></DialogHeader>
            <DialogFooter>
              <Button variant="outline" onClick={() => setFresh(false)}>Cancel</Button>
              <Button onClick={() => { setFresh(false); navigate("/starting?fresh=1"); }}>Continue</Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      )}
    </Page>
  );
}

function PhaseStartDialog({ phaseId, start, today, onClose }: { phaseId: string; start: string; today: string; onClose: () => void }) {
  const [d, setD] = React.useState(start);
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <DialogHeader><DialogTitle>Phase start</DialogTitle><DialogDescription>Food logs and weigh-ins before this date are kept but not used by the model.</DialogDescription></DialogHeader>
        <Input type="date" max={today} value={d} onChange={(e) => setD(e.target.value)} aria-label="Phase start date" />
        <DialogFooter>
          <Button variant="outline" onClick={onClose}>Cancel</Button>
          <Button disabled={!d} onClick={() => { mutate("setPhaseStart", { phaseId, date: d }, "Phase start saved"); onClose(); }}>Save</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

/* ---------- Starting calories questionnaire (decision #41) ---------- */

const ACTIVITY: { id: Activity; title: string; hint: string }[] = [
  { id: "SEDENTARY", title: "Sedentary", hint: "Desk job, little walking, no training" },
  { id: "LIGHT", title: "Light", hint: "Desk job with daily walks or 1–2 easy sessions" },
  { id: "MODERATE", title: "Moderate", hint: "On your feet part of the day or 3–4 sessions" },
  { id: "VERY", title: "Very active", hint: "Physical job or 5–6 hard sessions" },
  { id: "EXTRA", title: "Extra active", hint: "Physical job plus daily hard training" },
];
const k10 = (v: number) => Math.round(v / 10) * 10;

export function StartingScreen() {
  const route = useRoute();
  const fresh = route.params.get("fresh") === "1";
  const v = useQuery<SettingsView>("settings");
  const e = useQuery<Energy>("energy");
  const today = useStore((s) => s.today);
  const s = v.settings;
  const [step, setStep] = React.useState(0);
  const [sex, setSex] = React.useState<Sex>(s.profileSex ?? "MALE");
  const [birthYear, setBirthYear] = React.useState<number | null>(s.birthYear);
  const [height, setHeight] = React.useState<number | null>(s.heightCm);
  const [weight, setWeight] = React.useState<number | null>(v.trendKg != null ? Math.round(v.trendKg * 10) / 10 : null);
  const [aWeek, setAWeek] = React.useState<Activity | null>(s.aWeekActivity);
  const [bWeek, setBWeek] = React.useState<Activity | null>(s.bWeekActivity);
  const age = birthYear ? Number(today.slice(0, 4)) - birthYear : null;
  const aboutValid = age != null && age >= 14 && age <= 100 && height != null && height >= 120 && height <= 230 && weight != null && weight >= 30 && weight <= 300;
  const est = useQuery<Starting>("starting", step === 2 ? { sex, birthYear, heightCm: height, weightKg: weight, aWeek, bWeek, forFreshStart: fresh } : {});
  const keep = e.maintenance;
  const finish = (kcal: number) => {
    saveSettings({ profileSex: sex, birthYear, heightCm: height, aWeekActivity: aWeek, bWeekActivity: bWeek });
    if (fresh) mutate("startFresh", { kcal }, `New phase started today at ${fmt(kcal)} kcal. Nothing was deleted.`);
    else mutate("setStartingMaintenance", { phaseId: v.phase.id, kcal }, `Starting maintenance set to ${fmt(kcal)} kcal.`);
    navigate("/energy", true);
  };
  const titles = ["About you", "How active are your weeks?", "Your starting estimate"];
  return (
    <Page>
      <ScreenHeader title={titles[step]} subtitle={`Starting calories · step ${step + 1} of 3`} backTo={fresh ? "/settings" : "/energy"} />
      {step === 0 && (
        <Card className="flex flex-col gap-4">
          <div className="grid gap-1.5"><Label>Sex</Label><div className="flex gap-1.5">{(["MALE", "FEMALE"] as const).map((x) => <Pill key={x} active={sex === x} onClick={() => setSex(x)}>{x === "MALE" ? "Male" : "Female"}</Pill>)}</div></div>
          <div className="flex items-center gap-3"><div className="flex-1"><div className="text-[14px] font-bold">Birth year</div>{age != null && age >= 14 && age <= 100 && <div className="text-[12px] text-muted">{age} years</div>}</div><NumberField value={birthYear} digits={0} allowEmpty min={1900} max={2100} label="Birth year" onCommit={(x) => setBirthYear(x)} className="w-24" /></div>
          <div className="flex items-center gap-3"><div className="flex-1 text-[14px] font-bold">Height</div><NumberField value={height} digits={0} allowEmpty label="Height in centimetres" onCommit={setHeight} className="w-24" /><span className="w-6 text-[12px] text-muted">cm</span></div>
          <div className="flex items-center gap-3"><div className="flex-1"><div className="text-[14px] font-bold">Weight</div>{v.trendKg != null && <div className="text-[12px] text-muted">From your weight trend · edit if needed</div>}</div><NumberField value={weight} digits={1} allowEmpty label="Weight in kilograms" onCommit={setWeight} className="w-24" /><span className="w-6 text-[12px] text-muted">kg</span></div>
          <p className="text-[12px] font-semibold text-muted">These only seed your starting maintenance. From the first check-in on, only what you eat and what the scale shows move it.</p>
          <Button disabled={!aboutValid} onClick={() => setStep(1)}>Next</Button>
          <Button variant="link" size="sm" className="text-muted" onClick={() => finish(k10(keep))}>Skip and start at {fmt(k10(keep))} kcal (current estimate)</Button>
        </Card>
      )}
      {step === 1 && (
        <div className="flex flex-col gap-4">
          <div className="grid gap-4 md:grid-cols-2">
            {([["A", aWeek, setAWeek], ["B", bWeek, setBWeek]] as const).map(([w, val, set]) => (
              <Card key={w} className="flex flex-col gap-1.5">
                <div className="mb-1"><span className="text-[15px] font-extrabold">{w} week</span> <span className="text-[12px] font-semibold text-muted">a typical {w} week</span></div>
                {ACTIVITY.map((a) => (
                  <button key={a.id} onClick={() => set(a.id)} aria-pressed={val === a.id}
                    className={cn("rounded-[14px] border-[1.5px] px-3 py-2 text-left", val === a.id ? "border-accent bg-accent-bg" : "border-line hover:bg-bg")}>
                    <div className="text-[13px] font-bold">{a.title}</div><div className="text-[11px] font-semibold text-muted">{a.hint}</div>
                  </button>
                ))}
              </Card>
            ))}
          </div>
          <div className="flex gap-2"><Button variant="outline" onClick={() => setStep(0)}>Back</Button><Button className="flex-1" disabled={!aWeek || !bWeek} onClick={() => setStep(2)}>See estimate</Button></div>
        </div>
      )}
      {step === 2 && (
        <div className="flex flex-col gap-4">
          {est.error ? <Card><p className="text-[13px] font-semibold text-danger">{est.error}</p></Card> : est.suggested != null && <EstimateCard est={est} />}
          {est.suggested != null && (
            <Card className="flex flex-col gap-2">
              <h2 className="text-[15px] font-extrabold">What happens next</h2>
              <p className="text-[13px] font-semibold text-muted">
                {fresh ? <>New phase starts today at <b className="text-ink">{fmt(k10(est.suggested))} kcal</b>. </> : <>Your current phase uses <b className="text-ink">{fmt(k10(est.suggested))} kcal</b> as its starting maintenance. </>}
                From the first check-in on, maintenance adapts to what you eat and what the scale shows.
              </p>
              <Button onClick={() => finish(k10(est.suggested!))}>{fresh ? `Start new phase at ${fmt(k10(est.suggested))} kcal` : `Use ${fmt(k10(est.suggested))} kcal`}</Button>
            </Card>
          )}
          <Button variant="outline" onClick={() => setStep(1)}>Back</Button>
        </div>
      )}
    </Page>
  );
}

function EstimateCard({ est }: { est: Starting }) {
  const rows: { name: string; sub: string | null; kcal: number; sd: number; color: string }[] = [];
  for (const m of est.methods ?? []) {
    if (m.method === "OWN_DATA") continue;
    rows.push({ name: m.method === "MIFFLIN_ST_JEOR" ? "Mifflin-St Jeor" : "Harris-Benedict", sub: null, kcal: m.kcal, sd: m.sd, color: "var(--color-subtle)" });
  }
  if (est.formulaAverage != null) rows.push({ name: "Formula average", sub: `× ${est.activityFactor?.toFixed(2)} activity`, kcal: est.formulaAverage, sd: 250, color: "var(--color-ink)" });
  if (est.ownKcal != null) rows.push({ name: "Your last phase", sub: est.ownFrom && est.ownTo ? `measured, ${shortDate(est.ownFrom)} – ${shortDate(est.ownTo)}` : null, kcal: est.ownKcal, sd: est.ownSd ?? 0, color: "var(--color-fat)" });
  const lo = Math.min(...rows.map((r) => r.kcal - r.sd)) - 100, hi = Math.max(...rows.map((r) => r.kcal + r.sd)) + 100;
  const x = (v: number) => `${((v - lo) / (hi - lo)) * 100}%`;
  return (
    <Card className="flex flex-col gap-3">
      <div className="text-[12px] font-bold text-muted">Starting maintenance</div>
      <div className="text-[14px] font-bold"><span className="text-[32px] font-extrabold tnum">{fmt(k10(est.suggested!))}</span> kcal/day <span className="text-muted">±{fmt(k10(est.suggestedSd ?? 0))}</span></div>
      <div className="flex flex-col gap-2.5">
        {rows.map((r) => (
          <div key={r.name} className="grid grid-cols-[130px_minmax(0,1fr)_56px] items-center gap-2 sm:grid-cols-[170px_minmax(0,1fr)_60px]">
            <div className="min-w-0"><div className="truncate text-[13px] font-bold">{r.name}</div>{r.sub && <div className="truncate text-[11px] font-semibold text-muted">{r.sub}</div>}</div>
            <div className="relative h-[18px]" role="img" aria-label={`${r.name} ${fmt(k10(r.kcal))} plus or minus ${fmt(k10(r.sd))} kcal`}>
              <div className="absolute inset-x-0 top-1/2 h-0.5 -translate-y-1/2 bg-line-2" />
              <div className="absolute top-1/2 h-2 -translate-y-1/2 rounded-full opacity-25" style={{ left: x(r.kcal - r.sd), width: `calc(${x(r.kcal + r.sd)} - ${x(r.kcal - r.sd)})`, background: r.color }} />
              <div className="absolute top-1/2 size-3 -translate-x-1/2 -translate-y-1/2 rounded-full" style={{ left: x(r.kcal), background: r.color }} />
              <div className="absolute inset-y-0 w-0.5 bg-accent" style={{ left: x(est.suggested!) }} />
            </div>
            <span className="text-right text-[13px] font-extrabold tnum">{fmt(k10(r.kcal))}</span>
          </div>
        ))}
      </div>
      <p className="text-[12px] font-semibold text-muted">{est.ownKcal != null ? "The two formulas are averaged. Your last phase measured your real burn, so it counts most." : "The two formulas are averaged: neither is reliably better for one person."} The green line is the suggestion.</p>
    </Card>
  );
}
