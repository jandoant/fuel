import * as React from "react";
import { navigate } from "@/lib/router";
import { useQuery } from "@/lib/store";
import { fmt, fmt1, shortDate, weekday } from "@/lib/format";
import { saveSettings } from "@/lib/settings";
import type { Energy, Rate } from "@/lib/types";
import { Card, Legend, Page, ScreenHeader, SectionTitle, StatusChip } from "@/components/fuel";
import { TimeChart, axisAround } from "@/components/charts";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

/* Energy (PRD §7.7, Energy.dc.html): maintenance estimate, goal, target until the next check-in, rate, Garmin card. */

const pct = (v: number) => `${v > 0 ? "+" : v < 0 ? "−" : "±"}${Math.abs(v).toFixed(2)} %`;
export const rateText: Record<Rate["status"], string> = {
  ON_TRACK: "On track", FASTER_THAN_GOAL: "Faster than goal", SLOWER_THAN_GOAL: "Slower than goal", LOSING: "Losing", GAINING: "Gaining",
};

export function EnergyScreen() {
  const e = useQuery<Energy>("energy");
  const [goalKg, setGoalKg] = React.useState<string | null>(null);
  const settings = useQuery<{ settings: { goalWeightKg: number | null } }>("settings").settings;
  const series = e.series.filter((s) => s.date >= e.phase.start);
  const from = series[0]?.date ?? e.today;
  const isMaintain = e.goalLow === 0 && e.goalHigh === 0;
  return (
    <Page wide>
      <ScreenHeader title="Energy" subtitle={`${e.phase.name} · since ${shortDate(e.phase.start)}`}
        right={<Button variant="outline" size="sm" onClick={() => navigate("/checkin")}>Check-in</Button>} />
      {e.virtualPhase && (
        <p className="rounded-[12px] bg-warn-bg px-3 py-2 text-[12px] font-semibold text-warn">
          No phase has synced from the phone yet, so this starts from {fmt(e.startingMaintenance)} kcal today. Estimate starting calories or start a phase in Settings.
        </p>
      )}
      <div className="grid gap-4 lg:grid-cols-2">
        <Card className="lg:col-span-2">
          <div className="text-[12px] font-semibold text-muted">Maintenance</div>
          <div className="flex items-end justify-between">
            <span className="text-[13px] font-semibold"><span className="text-[30px] font-extrabold tnum">{fmt(e.maintenance)}</span> kcal/day</span>
            <span className="text-[15px] font-extrabold text-muted tnum">±{fmt(e.maintenanceSd)}</span>
          </div>
          <div className="mt-2">
            <TimeChart from={from} to={e.today} height={170} label={`Maintenance estimate, now ${fmt(e.maintenance)} ± ${fmt(e.maintenanceSd)} kcal per day`}
              left={axisAround(series.flatMap((s) => [s.kcal - s.sd, s.kcal + s.sd]), 100)}
              series={[
                { kind: "band", points: series.map((s) => [s.date, s.kcal - s.sd, s.kcal + s.sd]), color: "var(--color-accent-bg)" },
                { kind: "line", points: series.map((s) => [s.date, s.kcal]), color: "var(--color-accent)", width: 2.5, stepped: true },
              ]} />
          </div>
          <Legend items={[{ color: "var(--color-accent)", label: "estimate", kind: "line" }, { color: "var(--color-accent-bg)", label: "likely range" }]} />
          <p className="mt-2 text-[12px] font-semibold text-muted">
            {e.balance ? `Weight trend ${e.balance.kgPerWeek >= 0 ? "+" : "−"}${Math.abs(e.balance.kgPerWeek).toFixed(2)} kg/week · last 28 days. ` : ""}
            Adapts at each check-in (every second Sunday) from logged intake and the weight trend. Started from {fmt(e.startingMaintenance)} kcal.
          </p>
          <Button variant="link" size="sm" className="mt-1 px-0" onClick={() => navigate("/starting")}>Estimate starting calories</Button>
        </Card>
        <Card>
          <SectionTitle>Goal</SectionTitle>
          <div className="flex flex-wrap gap-1.5">
            {e.presets.map((p) => {
              const on = p.low === e.goalLow && p.high === e.goalHigh;
              return (
                <button key={p.label} onClick={() => saveSettings({ goalLowPct: p.low, goalHighPct: p.high }, "Goal saved. Targets change at the next check-in.")} aria-pressed={on}
                  className={"h-9 rounded-full border-[1.5px] px-3 text-[13px] font-bold " + (on ? "border-ink bg-ink text-white" : "border-input bg-surface hover:bg-bg")}>
                  {p.label}
                </button>
              );
            })}
          </div>
          {e.trendKg != null && (
            <p className="mt-3 text-[12px] font-semibold text-muted">
              {isMaintain ? `Keep weight stable at ${fmt1(e.trendKg)} kg trend weight`
                : `${Math.abs(e.goalKgHigh ?? 0).toFixed(2)}–${Math.abs(e.goalKgLow ?? 0).toFixed(2)} kg/week at ${fmt1(e.trendKg)} kg trend weight`}
            </p>
          )}
          <div className="mt-3 flex items-center gap-2">
            <label htmlFor="goal-kg" className="flex-1 text-[13px] font-semibold">Goal weight (optional, for projections)</label>
            <Input id="goal-kg" inputMode="decimal" className="w-20 text-right" value={goalKg ?? (settings.goalWeightKg?.toString() ?? "")}
              onChange={(ev) => setGoalKg(ev.target.value)}
              onBlur={() => {
                if (goalKg == null) return;
                const v = goalKg.trim() === "" ? null : Number(goalKg.replace(",", "."));
                if (v == null || (v >= 30 && v <= 250)) saveSettings({ goalWeightKg: v });
                setGoalKg(null);
              }} />
            <span className="text-[13px] font-semibold text-muted">kg</span>
          </div>
        </Card>
        <Card>
          <div className="text-[12px] font-semibold text-muted">Target until {weekday(e.nextCheckIn)} {shortDate(e.nextCheckIn)}</div>
          {!e.zone ? <p className="mt-1 text-[13px] font-semibold">Weigh in once in this phase to get a calorie zone.</p> : <>
            <div className="text-[13px] font-semibold"><span className="text-[24px] font-extrabold tnum">{fmt(e.zone.target)}</span> kcal · band {fmt(e.zone.low)}–{fmt(e.zone.high)}</div>
            {e.targetHeld && <p className="text-[12px] font-semibold text-warn">Held: no weigh-in for 7 days or more.</p>}
            <p className="mt-2 text-[12px] font-semibold text-muted"><b className="text-ink">Protein and fat</b> from your g/kg ranges · carbs fill the rest
              {e.indicativeCarbs ? ` (about ${e.indicativeCarbs.text} g)` : ""}</p>
            <p className="mt-1 text-[12px] font-semibold text-muted">This is week {e.weekType} of the two-week cycle.</p>
          </>}
          <div className="mt-4 flex items-center gap-2 border-t border-line-2 pt-3">
            <span className="text-[13px] font-semibold text-muted">Actual rate</span>
            <span className="flex-1 text-[15px] font-extrabold tnum">{e.rate ? pct(e.rate.pctPerWeek) : "—"}</span>
            {e.rate && <StatusChip status={{ tone: e.rate.status === "ON_TRACK" ? "ok" : "warning" }} text={rateText[e.rate.status]} />}
          </div>
          <p className="mt-1 text-[12px] font-semibold text-muted">Goal {pct(e.goalLow)} to {pct(e.goalHigh)} per week · from the 28-day weigh-in regression</p>
          {e.rate?.fastLossWarning && <p className="mt-1 text-[12px] font-semibold text-danger">Losing faster than 1 % per week — consider eating a bit more.</p>}
        </Card>
        {e.garminEnabled && (
          <Card className="lg:col-span-2">
            <SectionTitle>Garmin calibration</SectionTitle>
            {!e.garmin ? <p className="text-[13px] font-semibold text-muted">Needs at least 8 weeks of Garmin energy and food logs (have ~{Math.floor(e.garminDays / 7)} weeks of Garmin data).</p> : <>
              <p className="text-[14px] font-semibold">Real expenditure ≈ {fmt(e.garmin.intercept)} + {e.garmin.factor.toFixed(2)} × Garmin active kcal</p>
              <p className="text-[12px] font-semibold text-muted">Factor likely {e.garmin.factorLow.toFixed(2)}–{e.garmin.factorHigh.toFixed(2)} · Garmin total is {fmt(e.garmin.totalRatio * 100)} % of real ({e.garmin.weeks} weeks)</p>
            </>}
            <p className="mt-2 text-[11px] font-medium text-subtle">Display only — never used for targets. Logging bias cannot be separated from Garmin's error.</p>
          </Card>
        )}
      </div>
    </Page>
  );
}
