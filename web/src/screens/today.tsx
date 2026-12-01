import * as React from "react";
import { AlertTriangle } from "lucide-react";
import { useQuery, useStore } from "@/lib/store";
import { href, navigate } from "@/lib/router";
import { fmt, fmt1, longDate } from "@/lib/format";
import { cn } from "@/lib/utils";
import type { Day, Energy, Slot } from "@/lib/types";
import { CalorieBar, Card, Legend, MacroRings, Page, ScreenHeader, toneText } from "@/components/fuel";
import { MealTimeline } from "@/components/entry";
import { MicrosSection } from "@/components/micros";
import { Button } from "@/components/ui/button";
import { StickySummary, useScrolledPast } from "@/components/sticky-summary";

/* Today (PRD §7.1, Main.dc.html). Always today, no day switching. Numbers on top, the plan below (stacked at every width). */

export function CaloriesBlock({ day, onClick }: { day: Day; onClick?: () => void }) {
  const cal = day.summary.calories;
  return (
    <button onClick={onClick} className="flex w-full flex-col gap-2 rounded-[14px] text-left" aria-label="Calories, see energy details">
      <div className="flex items-end justify-between gap-3">
        <h2 className="text-[15px] font-extrabold">Calories</h2>
        {cal.headline != null && (
          <span className={cn("text-[12px] font-semibold", cal.overGoal ? "text-danger" : "text-muted")}>
            <span className="text-[22px] font-extrabold text-ink tnum">{fmt(cal.headline)}</span> {cal.overGoal ? "over goal" : "left"}
          </span>
        )}
      </div>
      <CalorieBar eaten={cal.eaten} planned={cal.planned} zone={cal.zone} />
      <div className="flex items-center justify-between gap-3 text-[11px] font-semibold text-muted">
        <span>
          {day.eatenHasEstimates && "about "}<b className="font-extrabold text-ink tnum">{fmt(cal.eaten)}</b> eaten · <b className="font-extrabold text-ink tnum">+{fmt(cal.stillPlanned)}</b> planned
          {cal.zone && <> · goal <span className="tnum">{fmt(cal.zone.low)}–{fmt(cal.zone.high)}</span></>}
        </span>
        <span className={cn("flex items-center gap-1 truncate font-extrabold", toneText[cal.status.tone])}>
          {cal.status.tone === "danger" && <AlertTriangle className="size-3" />}{cal.text}
        </span>
      </div>
    </button>
  );
}

export function MacrosBlock({ day }: { day: Day }) {
  return (
    <div className="flex flex-col gap-3">
      <div className="flex items-center justify-between gap-3">
        <h2 className="text-[15px] font-extrabold">Macros</h2>
        <Legend items={[{ color: "var(--color-muted)", label: "eaten" }, { color: "var(--color-dashed)", label: "planned" }, { color: "var(--color-ink)", label: "goal", kind: "line" }]} />
      </div>
      <a href={href("/targets")} aria-label="Edit macro and fiber targets" className="rounded-[14px]">
        <MacroRings summary={day.summary} />
      </a>
    </div>
  );
}

export function Today() {
  const today = useStore((s) => s.today);
  const day = useQuery<Day>("day", { date: today });
  const slots = useQuery<Slot[]>("slots");
  const energy = useQuery<Energy>("energy");
  const empty = day.sections.every((s) => s.entries.length === 0);
  const [overviewRef, past] = useScrolledPast<HTMLDivElement>();
  return (
    <Page wide>
      <ScreenHeader
        title="Today"
        subtitle={longDate(today)}
        right={
          <a href={href("/body")} className="flex h-11 items-center gap-1 rounded-full bg-surface px-3.5 shadow-soft hover:bg-line-2"
            aria-label={day.trendKg != null ? `Trend weight ${fmt1(day.trendKg)} kg` : "No weigh-in yet, open Body"}>
            <span className="text-[13px] font-extrabold tnum">{day.trendKg != null ? fmt1(day.trendKg) : "—"}</span>
            <span className="text-[13px] font-semibold text-muted">kg</span>
          </a>
        }
      />
      <StickySummary summary={day.summary} show={past} label="Today's calories and macros" />
      <div className="flex flex-col gap-5">
        <div className="flex flex-col gap-4">
          <Card ref={overviewRef as React.Ref<HTMLElement>} className="flex flex-col gap-5">
            <CaloriesBlock day={day} onClick={() => navigate("/energy")} />
            {energy.rate?.fastLossWarning && (
              <p className="rounded-[12px] bg-danger-bg px-3 py-2 text-[12px] font-semibold text-danger">
                You are losing more than 1 % of your weight per week — consider eating a bit more.
              </p>
            )}
            <MacrosBlock day={day} />
          </Card>
          <MicrosSection micros={day.micros} framed title="Micronutrients today" />
        </div>
        <section className="flex flex-col gap-3">
          <div className="flex items-center justify-between">
            <h2 className="text-[17px] font-extrabold">Today's plan</h2>
            <Button variant="link" size="sm" onClick={() => navigate(`/plan?date=${today}`)}>Edit plan</Button>
          </div>
          {empty && <p className="text-[13px] font-semibold text-muted">Nothing planned yet. Add what you'll eat, or copy a day from the calendar.</p>}
          <MealTimeline sections={day.sections} date={today} today={today} slots={slots} />
        </section>
      </div>
    </Page>
  );
}
