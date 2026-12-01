import * as React from "react";
import { useQuery } from "@/lib/store";
import { fmt, fmt1, signed } from "@/lib/format";
import type { Trends } from "@/lib/types";
import { Card, Empty, Legend, Page, ScreenHeader, SectionTitle, Stat } from "@/components/fuel";
import { RangeTabs, TimeChart, axisAround } from "@/components/charts";
import { MicrosSection } from "@/components/micros";

/* Trends (PRD §7.8, Trends.dc.html): intake against the stepped target with the weight trend, fiber, micros on average. */

export function TrendsScreen() {
  const [range, setRange] = React.useState(0);
  const t = useQuery<Trends>("trends", { range });
  const span = t.bucket === "DAY" ? 1 : t.bucket === "WEEK" ? 7 : 30;
  const unit = t.bucket === "DAY" ? "daily" : t.bucket === "WEEK" ? "weekly avg" : "monthly avg";
  const units = t.bucket === "DAY" ? "days" : t.bucket === "WEEK" ? "weeks" : "months";
  const left = [...t.intake.map((b) => b.value ?? 0), ...t.targets.map((b) => b.value ?? 0)];
  const maxL = Math.max(...left, 2500);
  const fibMax = Math.max(t.fiberMin * 1.6, ...t.fiber.map((b) => (b.value ?? 0) * 1.1));
  return (
    <Page wide>
      <ScreenHeader title="Trends" subtitle={`${t.loggedDays} logged days in this period`} right={<div className="hidden w-[320px] sm:block"><RangeTabs value={range} onChange={setRange} /></div>} />
      <div className="sm:hidden"><RangeTabs value={range} onChange={setRange} /></div>
      {t.loggedDays === 0 && t.weight.length === 0 ? (
        <Empty title="Nothing to show yet">Trends appear once days are logged. Days without a food log are left out, never counted as 0 kcal.</Empty>
      ) : (
        <div className="grid gap-4 lg:grid-cols-2 lg:items-start">
          <Card className="lg:col-span-2">
            <SectionTitle right={unit}>Calories &amp; weight</SectionTitle>
            <TimeChart from={t.from} to={t.to} height={230} label="Intake bars, stepped calorie target and weight trend"
              left={{ min: 0, max: maxL * 1.15, ticks: [maxL, maxL / 2] }}
              right={t.weight.length ? axisAround(t.weight.flatMap((w) => [w.trend, w.weight]), 0.2, fmt1) : null}
              series={[
                { kind: "bars", points: t.intake.map((b) => [b.start, b.value]), days: span, color: "var(--color-accent-soft)" },
                { kind: "line", points: t.targets.filter((b) => b.value != null).map((b) => [b.start, b.value!]), color: "var(--color-ink)", width: 1.5, stepped: true, dashed: true },
                { kind: "line", side: "right", points: t.weight.map((w) => [w.date, w.trend]), color: "var(--color-protein)", width: 2 },
                { kind: "dots", side: "right", points: t.weight.map((w) => [w.date, w.weight]), color: "var(--color-protein-soft)", r: 1.8 },
              ]} />
            <Legend items={[{ color: "var(--color-accent-soft)", label: "intake (kcal, left)" }, { color: "var(--color-ink)", label: "target", kind: "dash" }, { color: "var(--color-protein)", label: "weight trend (kg, right)", kind: "line" }]} />
            <div className="mt-3 grid grid-cols-3 gap-4">
              <Stat label="Avg intake" value={fmt(t.avgIntake)} />
              <Stat label="Avg target" value={fmt(t.avgTarget)} />
              <Stat label="Weight" value={t.weightChange == null ? "—" : `${signed(t.weightChange, 1)} kg`} />
            </div>
          </Card>
          <Card>
            <SectionTitle right={<>avg <b className="text-ink">{t.fiberAvg == null ? "—" : `${fmt(t.fiberAvg)} g`}</b> · ≥{t.fiberMin} g on {t.fiberHits}/{t.fiberWithData} {units}</>}>Fiber</SectionTitle>
            <TimeChart from={t.from} to={t.to} height={140} label={`Fiber against the ${t.fiberMin} gram minimum`}
              left={{ min: 0, max: fibMax, ticks: [t.fiberMin], format: (v) => `${Math.round(v)}g` }}
              series={[
                { kind: "bars", points: t.fiber.map((b) => [b.start, b.value]), days: span, color: "var(--color-fiber-soft)" },
                { kind: "hline", value: t.fiberMin, color: "var(--color-fiber)" },
              ]} />
          </Card>
          <MicrosSection micros={t.micros} framed title="Micronutrients · average of logged days" />
        </div>
      )}
    </Page>
  );
}
