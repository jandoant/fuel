import * as React from "react";
import { useQuery } from "@/lib/store";
import { fmt1, shortDate, signed, weekday } from "@/lib/format";
import type { Body } from "@/lib/types";
import { Card, Empty, Legend, Page, ScreenHeader, SectionTitle } from "@/components/fuel";
import { RangeScale, RangeTabs, TimeChart, axisAround } from "@/components/charts";

/* Body (PRD §7.6, Body.dc.html): trend weight, balance from weight alone, composition (display only), recent weigh-ins. */

export function BodyScreen() {
  const [range, setRange] = React.useState(0);
  const b = useQuery<Body>("body", { range });
  if (!b.points.length && !b.recent.length) {
    return (
      <Page>
        <ScreenHeader title="Body" subtitle="Weight and composition" />
        <Empty title="No weigh-ins yet">Weigh-ins come from the phone (Fitdays → Google Health → Health Connect) and sync here automatically.</Empty>
      </Page>
    );
  }
  const byDay = new Map<string, { w?: number; bf?: number; origin: string }>();
  for (const m of b.recent) {
    const d = byDay.get(m.date) ?? { origin: m.origin };
    if (m.type === "WEIGHT" && d.w == null) d.w = m.value;
    if (m.type === "BODY_FAT" && d.bf == null) d.bf = m.value;
    byDay.set(m.date, d);
  }
  const days = [...byDay.entries()].sort((a, c) => c[0].localeCompare(a[0])).slice(0, 10);
  const origins = [...new Set(b.recent.map((m) => m.origin))];
  const bal = b.balance;
  return (
    <Page wide>
      <ScreenHeader title="Body" subtitle="Weight and composition" right={<div className="hidden w-[320px] sm:block"><RangeTabs value={range} onChange={setRange} /></div>} />
      <div className="sm:hidden"><RangeTabs value={range} onChange={setRange} /></div>
      <div className="grid gap-4 lg:grid-cols-2">
        <Card className="lg:col-span-2">
          <div className="mb-2 flex items-end justify-between gap-3">
            <div>
              <div className="text-[12px] font-semibold text-muted">Trend weight</div>
              <div className="text-[13px] font-semibold"><span className="text-[30px] font-extrabold tnum">{fmt1(b.trendKg)}</span> kg</div>
            </div>
            {b.changeKg != null && (
              <div className="text-right">
                <div className="text-[15px] font-extrabold tnum">{signed(b.changeKg, 1)} kg</div>
                <div className="text-[12px] font-semibold text-muted">change in period</div>
              </div>
            )}
          </div>
          <TimeChart from={b.from} to={b.to} height={220} label={`Trend weight chart, ${b.points.length} weigh-ins`}
            left={axisAround(b.points.flatMap((p) => [p.weight, p.trend]), 0.4, fmt1)}
            series={[
              { kind: "dots", points: b.points.map((p) => [p.date, p.weight]), color: "var(--color-faint)", r: 2.5 },
              { kind: "line", points: b.points.map((p) => [p.date, p.trend]), color: "var(--color-accent)", width: 2.5 },
            ]} />
          <Legend items={[{ color: "var(--color-faint)", label: "Daily weigh-in" }, { color: "var(--color-accent)", label: "Trend", kind: "line" }]} />
        </Card>
        <Card>
          <SectionTitle right="last 28 days">Balance from weight</SectionTitle>
          {!bal ? <p className="text-[13px] font-semibold text-muted">Needs at least 3 weigh-ins in the last 28 days.</p> : (
            <div className="flex flex-col gap-3">
              <div className="flex items-end justify-between">
                <span className="text-[13px] font-semibold"><span className="text-[22px] font-extrabold tnum">≈ {signed(bal.kcalPerDay)}</span> kcal/day</span>
                <span className={"text-[14px] font-extrabold " + (bal.label === "DEFICIT" ? "text-accent-text" : bal.label === "SURPLUS" ? "text-fat" : "text-ink")}>{bal.label.toLowerCase()}</span>
              </div>
              <RangeScale value={bal.kcalPerDay} low={bal.low} high={bal.high} min={-600} max={600} labels={["−600", "0", "+600"]} />
              <p className="text-[12px] font-semibold text-muted">Likely {signed(bal.low)} to {signed(bal.high)} · trend {signed(bal.kgPerWeek, 2)} kg/week · no calorie data used</p>
            </div>
          )}
        </Card>
        <Card>
          <SectionTitle>Composition</SectionTitle>
          {!b.fat.length && !b.lean.length ? <p className="text-[13px] font-semibold text-muted">No body fat or lean mass readings from the scale yet.</p> : (
            <>
              <div className="mb-2 flex gap-6">
                {b.fatNow != null && <div><div className="text-[12px] font-extrabold text-fat">Body fat</div><div className="text-[15px] font-extrabold">≈ {fmt1(b.fatNow)} %</div><div className="text-[11px] font-semibold text-muted">{b.fatChange != null ? signed(b.fatChange, 1) : "—"} % in period</div></div>}
                {b.leanNow != null && <div><div className="text-[12px] font-extrabold text-protein">Lean mass</div><div className="text-[15px] font-extrabold">≈ {fmt1(b.leanNow)} kg</div><div className="text-[11px] font-semibold text-muted">{b.leanChange != null ? signed(b.leanChange, 1) : "—"} kg in period</div></div>}
              </div>
              <TimeChart from={b.from} to={b.to} height={140} label="Body composition: body fat on the left axis, lean mass on the right"
                left={{ min: 0, max: 30, ticks: [30, 15, 0], format: (v) => `${v}%` }}
                right={{ min: 0, max: 80, ticks: [80, 40, 0], format: (v) => `${v}kg` }}
                series={[
                  { kind: "band", points: b.fat.map((p) => [p.date, p.trend - p.band, p.trend + p.band]), color: "color-mix(in srgb, var(--color-fat-soft) 50%, transparent)" },
                  { kind: "line", points: b.fat.map((p) => [p.date, p.trend]), color: "var(--color-fat)" },
                  { kind: "band", side: "right", points: b.lean.map((p) => [p.date, p.trend - p.band, p.trend + p.band]), color: "color-mix(in srgb, var(--color-protein-soft) 50%, transparent)" },
                  { kind: "line", side: "right", points: b.lean.map((p) => [p.date, p.trend]), color: "var(--color-protein)" },
                ]} />
              <p className="mt-2 text-[11px] font-medium text-subtle">Estimated by the scale · line = smoothed trend, band = likely range · not used in calculations</p>
            </>
          )}
        </Card>
        <Card className="lg:col-span-2">
          <SectionTitle>Recent measurements</SectionTitle>
          <div className="grid gap-x-8 sm:grid-cols-2">
            {days.map(([d, v]) => (
              <div key={d} className="flex items-center border-b border-line-2 py-2 text-[13px]">
                <span className="flex-1 font-semibold">{weekday(d)} {shortDate(d)}</span>
                <span className="w-20 text-right font-bold tnum">{v.w != null ? `${fmt1(v.w)} kg` : "—"}</span>
                <span className="w-16 text-right text-muted tnum">{v.bf != null ? `${fmt1(v.bf)} %` : ""}</span>
              </div>
            ))}
          </div>
          {origins.length > 0 && <p className="mt-2 text-[11px] font-medium text-subtle">Source: {origins.join(", ")}</p>}
        </Card>
      </div>
    </Page>
  );
}
