import * as React from "react";
import { Check, ChevronLeft, ChevronRight } from "lucide-react";
import { useQuery } from "@/lib/store";
import { addDays, daysBetween, fmt, fmt1, shortDate, weekday } from "@/lib/format";
import { cn } from "@/lib/utils";
import type { Body, CheckIn, CheckIns, NutrientWeek, Tone, Zone } from "@/lib/types";
import { Card, Page, ScreenHeader, StatusChip } from "@/components/fuel";
import { TimeChart, axisAround } from "@/components/charts";
import { rateText } from "./energy";
import { Button } from "@/components/ui/button";

/*
 * Check-in (PRD §6.7, §7.9, decision #40; CheckIn.dc.html and CheckInReview.dc.html). Every second Sunday a cycle
 * check-in sets the target for the next two weeks; the Sunday in between is a review that only says whether you're on
 * track. Visual first: zone comparison, weight chart, nutrient bands, maintenance steering.
 */

const k10 = (v: number) => fmt(Math.round(v / 10) * 10);
const day = (d: string) => `${weekday(d)} ${shortDate(d)}`;
const signedKg = (v: number) => (v > 0.005 ? "+" : v < -0.005 ? "−" : "±") + fmt1(Math.abs(v)) + " kg";
const pctWk = (v: number) => `${v < 0 ? "−" : "+"}${Math.abs(v).toFixed(2)} %/wk`;
const goalLabel = (lo: number, hi: number) => (lo === 0 && hi === 0 ? "maintain" : `${pctWk(lo).replace(" %/wk", "")} to ${pctWk(hi)}`);

function Box({ title, chip, accent, children, className }: { title?: string; chip?: [string, Tone] | null; accent?: boolean; children: React.ReactNode; className?: string }) {
  return (
    <Card className={cn("flex flex-col gap-3", accent && "ring-[1.5px] ring-accent", className)}>
      {title && (
        <div className="flex items-center justify-between gap-3">
          <h2 className="text-[15px] font-extrabold">{title}</h2>
          {chip && <StatusChip status={{ tone: chip[1] }} text={chip[0]} />}
        </div>
      )}
      {children}
    </Card>
  );
}
const Meta = ({ children }: { children: React.ReactNode }) => <p className="text-[12px] font-semibold text-muted">{children}</p>;
function Stat({ label, value, sub, className }: { label: string; value: string; sub?: string | null; className?: string }) {
  return <div className="min-w-0"><div className="text-[11px] font-bold text-muted">{label}</div><div className={cn("truncate text-[16px] font-extrabold tnum", className)}>{value}</div>{sub && <div className="text-[11px] font-semibold text-muted">{sub}</div>}</div>;
}

function ZoneCompare({ before, after }: { before: Zone | null; after: Zone }) {
  const lo = Math.min(after.low, before?.low ?? after.low) - 150;
  const hi = Math.max(after.high, before?.high ?? after.high) + 80;
  const x = (v: number) => `${((v - lo) / (hi - lo)) * 100}%`;
  const w = (a: number, b: number) => `${((b - a) / (hi - lo)) * 100}%`;
  return (
    <div className="relative h-[78px]" role="img" aria-label={`New calorie zone ${k10(after.low)} to ${k10(after.high)}, target ${k10(after.target)}${before ? `, last cycle ${k10(before.low)} to ${k10(before.high)}` : ""}`}>
      {before && <>
        <div className="absolute top-2 h-3.5 rounded-full border-[1.5px] border-dashed border-subtle" style={{ left: x(before.low), width: w(before.low, before.high) }} />
        <div className="absolute top-1 h-5 w-0.5 bg-subtle" style={{ left: x(before.target) }} />
        <span className="absolute top-2 -translate-x-full pr-1.5 text-[10px] font-semibold text-subtle" style={{ left: x(before.low) }}>last cycle</span>
      </>}
      <div className="hatch absolute top-8 h-4 rounded-full bg-accent-soft" style={{ left: x(after.low), width: w(after.low, after.high) }} />
      <div className="absolute top-7 h-6 w-[3px] -translate-x-1/2 rounded bg-ink" style={{ left: x(after.target) }} />
      <span className="absolute top-8 -translate-x-full pr-1.5 text-[10px] font-extrabold text-accent-text" style={{ left: x(after.low) }}>new</span>
      {[after.low, after.target, after.high].map((v, i) => (
        <span key={i} className={cn("absolute top-[56px] -translate-x-1/2 text-[11px] tnum", i === 1 ? "font-extrabold" : "font-semibold text-muted")} style={{ left: x(v) }}>{k10(v)}</span>
      ))}
    </div>
  );
}

const NUTRIENT = {
  CALORIES: { name: "Calories", unit: "kcal", dot: "var(--color-ink)", band: "var(--color-accent-soft)" },
  PROTEIN: { name: "Protein", unit: "g", dot: "var(--color-protein)", band: "var(--color-protein-tint)" },
  FAT: { name: "Fat", unit: "g", dot: "var(--color-fat)", band: "var(--color-fat-tint)" },
  CARBS: { name: "Carbs", unit: "g", dot: "var(--color-carbs)", band: "var(--color-carbs-tint)" },
  FIBER: { name: "Fiber", unit: "g", dot: "var(--color-fiber)", band: "var(--color-fiber-tint)" },
} as const;
const DOT_Y = [0.3, 0.7, 0.5, 0.2, 0.8, 0.4, 0.6];

function NutrientRow({ n }: { n: NutrientWeek }) {
  const st = NUTRIENT[n.nutrient];
  const f = (v: number | null) => (v == null ? "—" : n.nutrient === "CALORIES" ? k10(v) : fmt(v));
  const ref = n.bandHigh != null && n.bandLow != null ? (n.bandLow + n.bandHigh) / 2 : n.bandLow ?? n.actualAvg ?? 1;
  const x = (v: number) => `${Math.max(1, Math.min(99, ((v / ref - 0.6) / 0.8) * 100))}%`;
  const good = n.loggedDays > 0 && n.daysInRange * 7 >= n.loggedDays * 5;
  return (
    <div className="grid grid-cols-[110px_minmax(0,1fr)_40px] items-center gap-2 sm:grid-cols-[140px_minmax(0,1fr)_44px]">
      <div className="min-w-0">
        <div className="truncate text-[12px] font-semibold">{st.name} <b className="tnum">{f(n.actualAvg)}</b> <span className="text-muted">{st.unit}</span></div>
        <div className="text-[11px] font-semibold text-muted">plan {f(n.plannedAvg)} {st.unit}</div>
      </div>
      <div className="relative h-7" role="img" aria-label={`${st.name}: ${n.loggedDays} daily values against the target range, average ${f(n.actualAvg)}`}>
        <div className="absolute inset-x-0 top-1/2 h-0.5 -translate-y-1/2 bg-line-2" />
        {n.bandLow != null && <div className="absolute inset-y-[17%] rounded-[5px]" style={{ left: x(n.bandLow), right: n.bandHigh != null ? `calc(100% - ${x(n.bandHigh)})` : "0", background: st.band }} />}
        {n.daily.map((v, i) => (
          <span key={i} className="absolute size-[7px] -translate-x-1/2 -translate-y-1/2 rounded-full ring-2 ring-surface" style={{ left: x(v), top: `${DOT_Y[i % DOT_Y.length] * 100}%`, background: st.dot }} />
        ))}
        {n.plannedAvg != null && <span className="absolute inset-y-[3px] w-1 -translate-x-1/2 rounded-sm border-[1.5px] border-muted bg-surface" style={{ left: x(n.plannedAvg) }} />}
        {n.actualAvg != null && <span className="absolute inset-y-[2px] w-[3px] -translate-x-1/2 rounded-sm bg-ink" style={{ left: x(n.actualAvg) }} />}
      </div>
      <span className={cn("text-right text-[12px] font-extrabold", good ? "text-accent-text" : "text-warn")}>{n.daysInRange}/{n.loggedDays}</span>
    </div>
  );
}
function NutrientLegend() {
  return (
    <div className="flex flex-wrap gap-3 text-[10px] font-bold text-muted">
      <span className="flex items-center gap-1"><span className="h-2 w-3 rounded-sm bg-protein-tint" /> target</span>
      <span className="flex items-center gap-1"><span className="size-1.5 rounded-full bg-protein" /> day</span>
      <span className="flex items-center gap-1"><span className="h-2.5 w-1 rounded-sm bg-ink" /> average</span>
      <span className="flex items-center gap-1"><span className="h-2.5 w-1 rounded-sm border-[1.5px] border-muted" /> plan</span>
    </div>
  );
}

function RateGauge({ value, low, high, status }: { value: number; low: number; high: number; status: CheckIn["rate"] extends infer R ? R extends { status: infer S } ? S : never : never }) {
  const min = Math.min(-1.25, low - 0.25, value - 0.1), max = Math.max(0.75, high + 0.25, value + 0.1);
  const x = (v: number) => `${((v - min) / (max - min)) * 100}%`;
  return (
    <div className="flex flex-col gap-1" role="img" aria-label={`Rate ${pctWk(value)}, goal ${goalLabel(low, high)}`}>
      <div className="relative h-3 rounded-full bg-track">
        <div className="hatch absolute inset-y-0 rounded-full bg-accent-soft" style={{ left: x(Math.min(low, high)), width: `calc(${x(Math.max(low, high))} - ${x(Math.min(low, high))})` }} />
        <div className="absolute top-1/2 h-1/2 w-px -translate-y-1/2 bg-subtle" style={{ left: x(0) }} />
        <div className={cn("absolute top-1/2 size-4 -translate-x-1/2 -translate-y-1/2 rounded-full border-[3px] border-white shadow-soft", status === "ON_TRACK" ? "bg-accent" : "bg-warn")} style={{ left: x(value) }} />
      </div>
      <div className="flex justify-between text-[10px] font-bold text-subtle"><span>{min.toFixed(1)} %</span><span>0</span><span>+{max.toFixed(1)} %</span></div>
    </div>
  );
}

function WeightChart({ c }: { c: CheckIn }) {
  const body = useQuery<Body>("body", { range: 2 });
  const from = addDays(c.windowStart, -14);
  const pts = body.points.filter((p) => p.date >= from && p.date <= c.windowEnd);
  if (pts.length < 2) return null;
  const vals = [...pts.map((p) => p.weight), c.avgWeightKg, c.prevAvgWeightKg].filter((v): v is number => v != null);
  return (
    <TimeChart from={from} to={c.windowEnd} height={150} endLabel={shortDate(c.windowEnd)} label={`Daily weigh-ins over four weeks${c.avgWeightKg ? `, average ${fmt1(c.avgWeightKg)} kg these two weeks` : ""}`}
      left={axisAround(vals, 0.3, fmt1)}
      series={[
        { kind: "dots", points: pts.filter((p) => p.date < c.windowStart).map((p) => [p.date, p.weight]), color: "var(--color-faint)", r: 3 },
        { kind: "dots", points: pts.filter((p) => p.date >= c.windowStart).map((p) => [p.date, p.weight]), color: "var(--color-accent)", r: 3 },
        ...(c.prevAvgWeightKg != null ? [{ kind: "line" as const, points: [[from, c.prevAvgWeightKg], [addDays(c.windowStart, -1), c.prevAvgWeightKg]] as [string, number][], color: "var(--color-subtle)", dashed: true }] : []),
        ...(c.avgWeightKg != null ? [{ kind: "line" as const, points: [[c.windowStart, c.avgWeightKg], [c.windowEnd, c.avgWeightKg]] as [string, number][], color: "var(--color-accent-text)", width: 2.5 }] : []),
      ]} />
  );
}

function Cycle({ c, all }: { c: CheckIn; all: CheckIn[] }) {
  const u = c.update!;
  const t = c.target;
  const after = t?.after ?? null;
  const delta = after && t?.before ? after.target - t.before.target : null;
  const chip: [string, Tone] | null = u.outcome === "FROZEN_WEIGHT_GAP" ? ["Held", "none"] : delta != null && Math.abs(delta) >= 5 ? [`${delta > 0 ? "▲" : "▼"} ${k10(Math.abs(delta))} kcal`, "ok"] : delta != null ? ["No change", "none"] : null;
  const skipped: Record<string, string> = {
    FROZEN_WEIGHT_GAP: "No weigh-in for 7 days or more, so the targets are held. ",
    SKIPPED_MISSING_LOGS: `Only ${c.loggedDays} days were logged, so maintenance was not adapted. `,
    SKIPPED_NO_WEIGHT_TREND: "Too few weigh-ins to measure a change, so maintenance was not adapted. ",
    SKIPPED_TOO_EARLY: "The phase only just started, so maintenance was not adapted yet. ",
  };
  const history = all.filter((x) => x.kind === "CYCLE" && x.date <= c.date && x.forecastHit != null).slice(0, 6).reverse();
  const minus = c.goalHigh <= 0;
  const maintain = c.goalLow === 0 && c.goalHigh === 0;
  return (
    <div className="grid gap-4 lg:grid-cols-2 lg:items-start">
      <Box accent className="lg:col-span-2">
        <div className="flex items-start justify-between gap-3">
          <div>
            <div className="text-[12px] font-bold text-muted">Your target for the next two weeks</div>
            <div className="text-[14px] font-bold"><span className="text-[34px] font-extrabold tnum">{after ? k10(after.target) : "—"}</span> kcal/day</div>
          </div>
          {chip && <StatusChip status={{ tone: chip[1] }} text={chip[0]} />}
        </div>
        {after && <ZoneCompare before={t?.before ?? null} after={after} />}
        {t?.macrosAfter && (
          <div className="grid grid-cols-4 gap-2">
            {[["var(--color-protein)", "Protein", `${t.macrosAfter.protein.text} g`], ["var(--color-fat)", "Fat", `${t.macrosAfter.fat.text} g`], ["var(--color-carbs)", "Carbs", "from plan"], ["var(--color-fiber)", "Fiber", `≥ ${t.macrosAfter.fiber.min} g`]].map(([col, n, v]) => (
              <div key={n}><div className="flex items-center gap-1.5 text-[11px] font-bold text-muted"><span className="size-2 rounded-sm" style={{ background: col }} />{n}</div><div className="truncate text-[13px] font-extrabold">{v}</div></div>
            ))}
          </div>
        )}
        {t?.capped && <Meta>Capped: a check-in moves the target by a limited amount (Settings).</Meta>}
        <Meta>{skipped[u.outcome] ?? ""}Stays the same every day until the next check-in on <b className="text-ink">{day(c.nextCheckIn)}</b>.</Meta>
      </Box>

      <Box title="Weight" chip={c.rate ? [rateText[c.rate.status], c.rate.status === "ON_TRACK" ? "ok" : "warning"] : null}>
        <div className="grid grid-cols-3 gap-3">
          <Stat label="Previous 2 weeks" value={c.prevAvgWeightKg != null ? `${fmt1(c.prevAvgWeightKg)} kg` : "—"} />
          <Stat label="These 2 weeks" value={c.avgWeightKg != null ? `${fmt1(c.avgWeightKg)} kg` : "—"} className="text-accent-text" />
          <Stat label="Change" value={c.weightChangeKg != null ? signedKg(c.weightChangeKg) : "—"} sub={u.kgPerDay != null ? `${signedKg(u.kgPerDay * 7)}/week` : null} />
        </div>
        <WeightChart c={c} />
        {c.rate && <RateGauge value={c.rate.pctPerWeek} low={c.goalLow} high={c.goalHigh} status={c.rate.status} />}
        <Meta>{u.evidence === "REGRESSION" ? "First check-in of the phase: the change comes from the weigh-ins of these two weeks alone." : "Each average holds one A week and one B week, so the difference between your weeks cancels out."}</Meta>
      </Box>

      <Box title="What you ate" chip={c.ateOnTarget == null ? null : c.ateOnTarget ? ["In zone", "ok"] : [(c.avgIntakeKcal ?? 0) < (c.zone?.low ?? 0) ? "Below zone" : "Above zone", "warning"]}>
        <div className="grid grid-cols-3 gap-3">
          <Stat label="Average" value={c.avgIntakeKcal != null ? `${k10(c.avgIntakeKcal)} kcal` : "—"} sub={c.zone ? `target ${k10(c.zone.target)}` : null} />
          <Stat label="A week" value={c.aWeekAvgKcal != null ? k10(c.aWeekAvgKcal) : "—"} />
          <Stat label="B week" value={c.bWeekAvgKcal != null ? k10(c.bWeekAvgKcal) : "—"} />
        </div>
        <div className="flex flex-col gap-1.5">{c.nutrients.map((n) => <NutrientRow key={n.nutrient} n={n} />)}</div>
        <NutrientLegend />
        <Meta>{c.loggedDays} of {c.windowDays} days logged. Days without a log are left out, never counted as 0.</Meta>
        {c.estimateDays > 0 && <Meta><span className="rounded-full bg-warn-bg px-2 py-0.5 font-extrabold text-warn">~ {c.estimateDays} of {c.loggedDays}</span> logged days had uncertain entries. They count in full, but the check-in trusts them a little less.</Meta>}
      </Box>

      {u.observedKcal != null && c.avgIntakeKcal != null && (
        <Box title="Your real maintenance">
          <Steering ate={c.avgIntakeKcal} observed={u.observedKcal} observedSd={u.observedSd ?? 0} prior={u.priorKcal} posterior={u.posteriorKcal} />
          <div className="flex flex-col gap-1 text-[13px]">
            {(() => {
              const fromBody = u.observedKcal! - c.avgIntakeKcal!;
              const rows: [string, string, string?][] = [
                ["You ate", k10(c.avgIntakeKcal!)],
                [`${fromBody >= 0 ? "+ From your body" : "− Stored in your body"} (${c.weightChangeKg != null ? signedKg(c.weightChangeKg) : ""})`, `${fromBody >= 0 ? "+" : "−"}${k10(Math.abs(fromBody))}`],
                ["= Measured these 2 weeks", k10(u.observedKcal!), "text-warn font-extrabold"],
                ["Previous estimate", k10(u.priorKcal), "text-muted"],
                [`New estimate · ${Math.round((u.gain ?? 0) * 100)} % of the gap`, k10(u.posteriorKcal), "text-accent-text font-extrabold"],
              ];
              return rows.map(([l, v, cls]) => <div key={l} className={cn("flex justify-between gap-3 font-semibold", cls)}><span className={cls ? "" : "text-muted"}>{l}</span><span className="font-bold tnum">{v}</span></div>);
            })()}
          </div>
          <Meta>Includes your training. The scale sees everything you burn, so watch calories are not added on top.</Meta>
          <Meta>1 kg of body weight is about 7,700 kcal. Two weeks of scale data can be off by about ±{k10(u.observedSd ?? 0)} kcal, so the estimate only moves part of the way. If the next check-in measures the same, it moves further.</Meta>
          {c.steering.length >= 2 && <SteeringHistory items={c.steering} />}
        </Box>
      )}

      {after && c.goalDeltaLow != null && c.goalDeltaHigh != null && t?.weightKg != null && (() => {
        const lo = Math.min(Math.abs(c.goalDeltaLow), Math.abs(c.goalDeltaHigh)), hi = Math.max(Math.abs(c.goalDeltaLow), Math.abs(c.goalDeltaHigh));
        return (
          <Box title="How the new target is set">
            <div className="grid grid-cols-[1fr_auto_1fr_auto_1.3fr] items-center gap-1.5">
              <Tile label="Maintenance" value={k10(u.posteriorKcal)} sub="estimate" />
              <span className="text-[16px] font-extrabold text-muted">{maintain ? "±" : minus ? "−" : "+"}</span>
              <Tile label="Goal" value={maintain ? "0" : `${k10(lo)}–${k10(hi)}`} sub={`of ${fmt1(t.weightKg)} kg`} />
              <span className="text-[16px] font-extrabold text-muted">=</span>
              <Tile label="Zone" value={`${k10(after.low)}–${k10(after.high)}`} sub={`target ${k10(after.target)}`} accent />
            </div>
            {!maintain && <Meta>{goalLabel(c.goalLow, c.goalHigh)} of {fmt1(t.weightKg)} kg is {(Math.abs(c.goalLow) / 100 * t.weightKg).toFixed(2)}–{(Math.abs(c.goalHigh) / 100 * t.weightKg).toFixed(2)} kg a week. At 7,700 kcal per kg that is {k10(lo)}–{k10(hi)} kcal a day {minus ? "below" : "above"} maintenance. The target is the middle.</Meta>}
          </Box>
        );
      })()}

      <Box title="Forecast" chip={history.length ? [`${history.filter((h) => h.forecastHit).length} of ${history.length} hit`, "none"] : null}>
        {c.forecastExpected != null && (
          <div className="grid grid-cols-2 gap-3">
            <Stat label="Expected last cycle" value={signedKg(c.forecastExpected)} />
            <Stat label="Actual" value={c.forecastActual != null ? signedKg(c.forecastActual) : "—"} className={c.forecastHit === false ? "text-warn" : ""} sub={c.forecastHit == null ? null : c.forecastHit ? "within ±0.2 kg" : "outside ±0.2 kg"} />
          </div>
        )}
        {history.length > 0 && (
          <div className="flex gap-1.5">
            {history.map((h) => (
              <div key={h.date} className="flex flex-col items-center gap-0.5">
                <span className={cn("grid h-[22px] w-10 place-items-center rounded-[6px] text-[11px] font-extrabold", h.forecastHit ? "bg-accent-bg text-accent-text" : "bg-warn-bg text-warn")}>{h.forecastHit ? "✓" : "✗"}</span>
                <span className="text-[10px] font-semibold text-subtle">{shortDate(h.date)}</span>
              </div>
            ))}
          </div>
        )}
        {c.nextForecastKg != null && after && (
          <p className="rounded-[12px] bg-bg px-3 py-2.5 text-[13px] font-semibold">Next: eating <b>{k10(after.target)}</b> on average should bring about <b>{signedKg(c.nextForecastKg)}</b> by {day(c.nextCheckIn)}.</p>
        )}
        {c.forecastExpected == null && !history.length && c.nextForecastKg == null && <Meta>The forecast starts at the next check-in.</Meta>}
      </Box>

      {c.compositionWeeks != null && c.fatMassChange != null && c.leanMassChange != null && (
        <p className="px-1 text-[12px] font-semibold text-muted lg:col-span-2">
          Composition ({c.compositionWeeks} weeks, low confidence): fat mass {word(c.fatMassChange)} ({c.fatMassChange >= 0 ? "+" : ""}{c.fatMassChange.toFixed(1)} kg), lean mass {word(c.leanMassChange)} ({c.leanMassChange >= 0 ? "+" : ""}{c.leanMassChange.toFixed(1)} kg).
        </p>
      )}
    </div>
  );
}
const word = (v: number) => (v < -0.2 ? "tending down" : v > 0.2 ? "tending up" : "steady");

function Tile({ label, value, sub, accent }: { label: string; value: string; sub: string; accent?: boolean }) {
  return (
    <div className={cn("min-w-0 rounded-[12px] px-2 py-2", accent ? "bg-accent-bg" : "bg-bg")}>
      <div className="text-[10px] font-bold text-muted">{label}</div>
      <div className={cn("truncate text-[14px] font-extrabold tnum", accent && "text-accent-text")}>{value}</div>
      <div className="truncate text-[10px] font-semibold text-muted">{sub}</div>
    </div>
  );
}

/** Ate → measured, and how far the estimate moved from the previous value towards it. */
function Steering({ ate, observed, observedSd, prior, posterior }: { ate: number; observed: number; observedSd: number; prior: number; posterior: number }) {
  const vals = [ate, observed - observedSd, observed + observedSd, prior, posterior];
  const lo = Math.min(...vals) - 100, hi = Math.max(...vals) + 100;
  const x = (v: number) => `${((v - lo) / (hi - lo)) * 100}%`;
  return (
    <div className="relative h-16" role="img" aria-label={`Measured ${k10(observed)}, previous estimate ${k10(prior)}, new estimate ${k10(posterior)} kcal`}>
      <div className="absolute inset-x-0 top-7 h-0.5 bg-line-2" />
      <div className="absolute top-5 h-[18px] rounded-full bg-warn-bg" style={{ left: x(observed - observedSd), width: `calc(${x(observed + observedSd)} - ${x(observed - observedSd)})` }} />
      <span className="absolute top-[22px] size-3 -translate-x-1/2 rounded-full border-2 border-fat bg-surface" style={{ left: x(observed) }} />
      <span className="absolute top-[24px] h-2 w-2 -translate-x-1/2 rounded-full bg-subtle" style={{ left: x(prior) }} />
      <span className="absolute top-[21px] size-3.5 -translate-x-1/2 rounded-full bg-accent ring-2 ring-surface" style={{ left: x(posterior) }} />
      <span className="absolute top-0 -translate-x-1/2 text-[10px] font-bold text-warn" style={{ left: x(observed) }}>measured</span>
      {Math.abs(prior - posterior) / (hi - lo) > 0.12 && <span className="absolute top-[44px] -translate-x-1/2 text-[10px] font-bold text-subtle" style={{ left: x(prior) }}>before</span>}
      <span className="absolute top-[44px] -translate-x-1/2 text-[10px] font-extrabold text-accent-text" style={{ left: x(posterior) }}>new</span>
    </div>
  );
}

function SteeringHistory({ items }: { items: CheckIn["steering"] }) {
  const pts = [...items].sort((a, b) => a.checkIn.localeCompare(b.checkIn));
  const vals = pts.flatMap((p) => [p.estimate, ...(p.observed != null ? [p.observed] : [])]);
  const lo = Math.min(...vals) - 80, hi = Math.max(...vals) + 80;
  const y = (v: number) => 100 - ((v - lo) / (hi - lo)) * 100;
  return (
    <div className="flex flex-col gap-1">
      <div className="flex items-center justify-between text-[12px] font-bold">
        <span>Last {items.length} check-ins</span>
        <span className="flex gap-3 text-[10px] text-muted"><span className="flex items-center gap-1"><span className="size-2 rounded-full border-2 border-fat" /> measured</span><span className="flex items-center gap-1"><span className="size-2 rounded-full bg-accent" /> estimate</span></span>
      </div>
      <div className="relative h-24">
        <svg className="absolute inset-0 size-full overflow-visible" viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden>
          <polyline fill="none" stroke="var(--color-accent)" strokeWidth={2} vectorEffect="non-scaling-stroke"
            points={pts.map((p, i) => `${((i + 0.5) / pts.length) * 100},${y(p.estimate)}`).join(" ")} />
        </svg>
        {pts.map((p, i) => (
          <React.Fragment key={p.checkIn}>
            {p.observed != null && <span className="absolute size-2.5 -translate-x-1/2 -translate-y-1/2 rounded-full border-2 border-fat bg-surface" style={{ left: `${((i + 0.5) / pts.length) * 100}%`, top: `${y(p.observed)}%` }} />}
            <span className="absolute size-2 -translate-x-1/2 -translate-y-1/2 rounded-full bg-accent" style={{ left: `${((i + 0.5) / pts.length) * 100}%`, top: `${y(p.estimate)}%` }} />
          </React.Fragment>
        ))}
      </div>
      <div className="flex justify-around text-[10px] font-semibold text-subtle">{pts.map((p) => <span key={p.checkIn}>{shortDate(p.checkIn)}</span>)}</div>
    </div>
  );
}

function CheckRow({ ok, title, detail }: { ok: boolean; title: string; detail: string }) {
  return (
    <div className="flex items-start gap-2.5">
      <span className={cn("grid size-[26px] shrink-0 place-items-center rounded-full", ok ? "bg-accent text-white" : "bg-warn-bg text-warn")}>{ok ? <Check className="size-3.5" strokeWidth={3} /> : <b>!</b>}</span>
      <div><div className="text-[14px] font-extrabold">{title}</div><div className="text-[12px] font-semibold text-muted">{detail}</div></div>
    </div>
  );
}

function Review({ c, weekType }: { c: CheckIn; weekType: string }) {
  const points = Object.fromEntries(c.review.map((r) => [r.topic, r]));
  const zone = c.zone;
  const onTrack = c.diagnosis === "ON_TRACK";
  const notEnough = c.diagnosis === "NOT_ENOUGH_DATA";
  const maintain = c.goalLow === 0 && c.goalHigh === 0;
  const cal = points.CALORIES;
  const rate = points.RATE;
  const cycleStart = addDays(c.nextCheckIn, -14);
  const done = Math.max(0, Math.min(14, daysBetween(cycleStart, c.date)));
  const rateTitle = !c.rate ? "Weight: not enough weigh-ins" : {
    ON_TRACK: maintain ? "Weight stable" : c.goalHigh > 0 ? "Gaining at your goal rate" : "Losing at your goal rate",
    FASTER_THAN_GOAL: "Faster than your goal", SLOWER_THAN_GOAL: "Slower than your goal", LOSING: "Weight drifting down", GAINING: "Weight drifting up",
  }[c.rate.status];
  return (
    <div className="grid gap-4 lg:grid-cols-2 lg:items-start">
      <Box accent={onTrack}>
        <div className="flex items-center justify-between">
          <span className="text-[12px] font-bold text-muted">Halfway through this cycle</span>
          <StatusChip status={{ tone: notEnough ? "none" : onTrack ? "ok" : "warning" }} text={notEnough ? "Not enough data" : onTrack ? "On track" : "Off track"} />
        </div>
        {cal && <CheckRow ok={cal.ok}
          title={cal.value == null || !zone ? "Calories: no log yet" : cal.ok ? "Calories in your zone" : cal.value < zone.low ? "Calories below your zone" : "Calories above your zone"}
          detail={cal.value != null && zone ? `Average ${k10(cal.value)} kcal · inside ${k10(zone.low)}–${k10(zone.high)} on ${cal.daysInRange} of ${cal.loggedDays} logged days${c.estimateDays > 0 ? ` · ${c.estimateDays} with uncertain entries` : ""}` : "Log your meals to get feedback"} />}
        {rate && <CheckRow ok={rate.ok} title={rateTitle} detail={rate.value != null ? `${pctWk(rate.value)} over the last 4 weeks · goal ${goalLabel(c.goalLow, c.goalHigh)}` : "Weigh in most mornings"} />}
        {(["PROTEIN", "FAT", "FIBER"] as const).map((k) => {
          const p = points[k];
          return p && !p.ok && p.loggedDays > 0 ? <CheckRow key={k} ok={false} title={`${NUTRIENT[k].name} off on some days`} detail={`In range on ${p.daysInRange} of ${p.loggedDays} logged days`} /> : null;
        })}
        <div className="border-t border-line pt-3">
          <div className="flex gap-[3px]" role="img" aria-label={`${done} of 14 days of this cycle done`}>
            {Array.from({ length: 14 }, (_, i) => <span key={i} className={cn("h-2 flex-1 rounded", i < done ? "bg-accent" : "bg-track")} />)}
          </div>
          <div className="mt-1 flex justify-between text-[10px] font-bold text-subtle"><span>{c.cycleFirstWeekType} WEEK</span><span>{c.cycleFirstWeekType === "A" ? "B" : "A"} WEEK</span></div>
        </div>
        <p className="text-[13px] font-semibold">No target change today. Keep <b>{zone ? `${k10(zone.target)} kcal` : "your target"}</b> until the check-in on <b>{day(c.nextCheckIn)}</b>.</p>
      </Box>
      <div className="flex flex-col gap-4">
        {c.rate && (
          <Box title="Weight trend">
            <RateGauge value={c.rate.pctPerWeek} low={c.goalLow} high={c.goalHigh} status={c.rate.status} />
            <Meta>From the last 4 weeks of weigh-ins (two A weeks and two B weeks). A single week would mostly show water from training.</Meta>
          </Box>
        )}
        <Box title={`This ${weekType} week`} chip={cal && cal.loggedDays > 0 ? [`${cal.daysInRange} of ${cal.loggedDays} in zone`, cal.ok ? "ok" : "warning"] : null}>
          <div className="flex flex-col gap-1.5">{c.nutrients.map((n) => <NutrientRow key={n.nutrient} n={n} />)}</div>
          <NutrientLegend />
        </Box>
      </div>
    </div>
  );
}

export function CheckInScreen() {
  const data = useQuery<CheckIns>("checkins");
  const [i, setI] = React.useState(0);
  const list = data.items;
  if (!list.length) {
    return (
      <Page>
        <ScreenHeader title="Check-in" />
        <Card className="flex flex-col gap-2">
          <p className="text-[14px] font-semibold">The first review appears on the Sunday that ends your first A week; targets change at the check-in a week later.</p>
          <Meta>Next check-in {day(data.nextCheckIn)}. Log your food and weigh in daily (at least 10 logged days and 8 weigh-ins per two weeks).</Meta>
        </Card>
      </Page>
    );
  }
  const idx = Math.min(i, list.length - 1);
  const c = list[idx];
  const weeks = c.kind === "CYCLE" ? "A + B" : `${c.windowWeekType} week`;
  return (
    <Page wide>
      <ScreenHeader
        title={`${c.kind === "CYCLE" ? "Check-in" : "Review"} · ${shortDate(c.date)}`}
        subtitle={`${weeks} · ${shortDate(c.windowStart)} – ${shortDate(c.windowEnd)} · ${c.loggedDays}/${c.windowDays} logged · ${c.weighIns}/${c.windowDays} weigh-ins`}
        right={<>
          <Button variant="ghost" size="icon" aria-label="Previous" disabled={idx >= list.length - 1} onClick={() => setI(idx + 1)}><ChevronLeft /></Button>
          <Button variant="ghost" size="icon" aria-label="Next" disabled={idx <= 0} onClick={() => setI(idx - 1)}><ChevronRight /></Button>
        </>}
      />
      {c.kind === "CYCLE" && c.update ? <Cycle c={c} all={list} /> : <Review c={c} weekType={c.windowWeekType} />}
    </Page>
  );
}
