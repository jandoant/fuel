import * as React from "react";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { useQuery, useStore } from "@/lib/store";
import { addDays, dayNum, fmt, longDate, mondayOf, monthName, parseIso, isoDate, shortDate, weekday } from "@/lib/format";
import { cn } from "@/lib/utils";
import type { CalendarDay, Day, Entry, Numbers } from "@/lib/types";
import { Card, Legend, MacroText, Page, ScreenHeader } from "@/components/fuel";
import { copyTo } from "@/components/entry";
import { CopyPreviewDialog } from "@/components/copy-preview";
import { MicrosSection } from "@/components/micros";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";

/* Calendar (PRD §7.5, Calendar.dc.html): week bars (default) and month dots, day details with copy actions. */

function WeekBars({ days, selected, today, onSelect }: { days: CalendarDay[]; selected: string; today: string; onSelect: (d: string) => void }) {
  const max = Math.max(...days.map((d) => (d.zone?.target ?? 2500) * 1.25), ...days.map((d) => Math.max(d.planned?.kcal ?? 0, d.eaten?.kcal ?? 0) * 1.1), 1);
  const logged = days.filter((d) => d.date < today && (d.eaten?.kcal ?? 0) > 0);
  const onTarget = logged.filter((d) => d.state === "fits").length;
  const avg = logged.length ? logged.reduce((s, d) => s + (d.eaten?.kcal ?? 0), 0) / logged.length : null;
  const H = 150;
  return (
    <Card>
      <div role="tablist" className="grid grid-cols-7 gap-1.5">
        {days.map((d) => {
          const on = d.date === selected;
          const e = d.eaten && d.eaten.kcal > 0 ? d.eaten : null;
          const planned = d.planned?.kcal ?? 0;
          const parts = e ? [[e.p * 4, "var(--color-protein)"], [e.f * 9, "var(--color-fat)"], [e.c * 4, "var(--color-carbs)"]] as const : [];
          return (
            <button key={d.date} role="tab" aria-selected={on} onClick={() => onSelect(d.date)}
              aria-label={`${longDate(d.date)}: ${fmt(e?.kcal ?? 0)} kcal eaten, ${fmt(planned)} planned`}
              className={cn("flex flex-col items-center rounded-[12px] px-1 py-1.5", on ? "bg-accent-bg" : "hover:bg-bg")}>
              <div className="relative w-full max-w-[44px]" style={{ height: H }}>
                <div className="absolute inset-x-[6px] bottom-0 flex flex-col-reverse overflow-hidden rounded-t-[6px]">
                  {parts.map(([k, c], i) => <div key={i} style={{ height: (H * k) / max, background: c }} />)}
                </div>
                {planned > (e?.kcal ?? 0) && (
                  <div className="absolute inset-x-[6px] bottom-0 rounded-[6px] border-[1.5px] border-dashed border-muted" style={{ height: (H * planned) / max }} />
                )}
                {d.zone && <div className="absolute inset-x-0 border-t-[1.5px] border-dashed border-ink" style={{ bottom: (H * d.zone.target) / max }} />}
              </div>
              <span className={cn("mt-1 text-[10px] font-bold tnum", e ? "text-ink" : "text-muted")}>{e ? fmt(e.kcal) : planned ? fmt(planned) : "–"}</span>
              <span className="text-[11px] font-semibold text-muted">{weekday(d.date)}</span>
              <span className={cn("text-[13px] font-bold", d.date === today && "text-accent-text")}>{dayNum(d.date)}</span>
            </button>
          );
        })}
      </div>
      <p className="mt-3 text-[12px] font-semibold text-muted">Avg <b className="text-ink">{avg == null ? "—" : fmt(avg)}</b> kcal · {onTarget}/{logged.length} on target</p>
      <div className="mt-1.5"><Legend items={[{ color: "var(--color-protein)", label: "Protein" }, { color: "var(--color-fat)", label: "Fat" }, { color: "var(--color-carbs)", label: "Carbs" }, { color: "var(--color-ink)", label: "target", kind: "dash" }]} /></div>
    </Card>
  );
}

function Dot({ state }: { state: CalendarDay["state"] }) {
  if (state === "fits") return <span className="size-1.5 rounded-full bg-accent" />;
  if (state === "off") return <span className="size-1.5 rounded-full bg-fat" />;
  if (state === "planned") return <span className="size-1.5 rounded-full border-[1.5px] border-muted" />;
  return <span className="size-1.5" />;
}

function MonthGrid({ days, month, selected, today, onSelect }: { days: CalendarDay[]; month: number; selected: string; today: string; onSelect: (d: string) => void }) {
  return (
    <Card className="p-3 sm:p-4">
      <div className="grid grid-cols-7 text-center text-[11px] font-bold text-muted">
        {["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"].map((d) => <span key={d} className="py-1">{d}</span>)}
      </div>
      <div className="grid grid-cols-7 gap-0.5">
        {days.map((d) => {
          const on = d.date === selected;
          const inMonth = parseIso(d.date).getMonth() === month;
          return (
            <button key={d.date} onClick={() => onSelect(d.date)} aria-label={`${longDate(d.date)}, ${d.state}`} aria-pressed={on}
              className={cn("flex aspect-square max-h-16 flex-col items-center justify-center gap-1 rounded-[10px]", on ? "bg-accent-bg" : "hover:bg-bg")}>
              <span className={cn("text-[13px]", d.date === today ? "font-extrabold text-accent-text" : "font-semibold", !inMonth && "text-faint")}>{dayNum(d.date)}</span>
              <Dot state={d.state} />
            </button>
          );
        })}
      </div>
      <div className="mt-2 flex gap-3 text-[10px] font-bold text-muted">
        <span className="flex items-center gap-1"><Dot state="fits" /> on target</span>
        <span className="flex items-center gap-1"><Dot state="off" /> off target</span>
        <span className="flex items-center gap-1"><Dot state="planned" /> planned</span>
      </div>
    </Card>
  );
}

function sum(ns: Numbers[]): Numbers {
  return ns.reduce((a, n) => ({ kcal: a.kcal + n.kcal, p: a.p + n.p, f: a.f + n.f, c: a.c + n.c, fib: a.fib + n.fib }), { kcal: 0, p: 0, f: 0, c: 0, fib: 0 });
}

function DayDetails({ date, today }: { date: string; today: string }) {
  const day = useQuery<Day>("day", { date });
  const entries = day.sections.flatMap((s) => s.entries);
  const showEaten = date <= today && entries.some((e) => e.eaten);
  const totals = sum((showEaten ? entries.filter((e) => e.eaten) : entries).map((e) => e.numbers));
  const approx = showEaten ? day.eatenHasEstimates : day.hasEstimates;
  const notToday = date !== today;
  // "+ Today" on one entry opens the copy preview (decision #65).
  const [preview, setPreview] = React.useState<Entry | null>(null);
  return (
    <Card className="flex flex-col gap-3">
      <div className="flex items-center justify-between gap-3">
        <h2 className="text-[16px] font-extrabold">{longDate(date)}</h2>
        {entries.length > 0 && notToday && <Button variant="link" size="sm" onClick={() => copyTo(entries.map((e) => e.id), today, undefined, "Day copied to today")}>Copy day to today</Button>}
      </div>
      <div className="text-[13px] font-semibold text-muted">
        {approx && "about "}<b className="text-ink tnum">{fmt(totals.kcal)}</b>{day.zone ? ` / ${fmt(day.zone.target)} kcal` : " kcal"} · {showEaten ? "eaten" : "planned"}
      </div>
      <MacroText n={{ ...totals, p: Math.round(totals.p), f: Math.round(totals.f), c: Math.round(totals.c), fib: Math.round(totals.fib) }} />
      {entries.length === 0 ? <p className="py-2 text-[13px] font-semibold text-muted">Nothing logged on this day.</p> : <>
        <MicrosSection micros={day.micros} />
        {day.sections.filter((s) => s.entries.length).map((s) => (
          <div key={s.slot.id} className="flex flex-col">
            <div className="flex items-center justify-between pt-1">
              <span className="text-[13px] font-semibold text-muted"><b className="text-ink">{s.slot.name}</b> · {fmt(s.kcal)} kcal</span>
              {notToday && <Button variant="link" size="sm" onClick={() => copyTo(s.entries.map((e) => e.id), today, undefined, `${s.slot.name} copied to today`)}>Copy meal</Button>}
            </div>
            {s.entries.map((e) => (
              <div key={e.id} className="flex items-center gap-2 py-1.5">
                <span className={cn("grid size-7 shrink-0 place-items-center rounded-[9px] text-[11px] font-extrabold", e.kind === "RECIPE" ? "bg-recipe-bg text-recipe" : "bg-bg text-muted")}>{e.kind === "RECIPE" ? "R" : e.title.slice(0, 1)}</span>
                <span className="min-w-0 flex-1">
                  <span className={cn("flex items-center gap-1.5 truncate text-[13px] font-bold", !e.eaten && "text-muted")}>{e.title}{!e.eaten && date < today && <Badge variant="neutral">not eaten</Badge>}</span>
                  <span className="flex items-baseline gap-2 text-[11px] font-semibold text-muted"><span className="truncate">{e.amountText}</span><MacroText n={e.numbers} className="text-[10px]" /></span>
                </span>
                <span className="text-[13px] font-extrabold tnum">{fmt(e.numbers.kcal)}</span>
                {notToday && <Button variant="link" size="sm" className="px-1.5" onClick={() => setPreview(e)}>+ Today</Button>}
              </div>
            ))}
          </div>
        ))}
      </>}
      {preview && <CopyPreviewDialog entry={preview} toDate={today} toSlot={preview.slotId} onClose={() => setPreview(null)} />}
    </Card>
  );
}

export function CalendarScreen() {
  const today = useStore((s) => s.today);
  const [mode, setMode] = React.useState<"week" | "month">("week");
  const [anchor, setAnchor] = React.useState(today);
  const [selected, setSelected] = React.useState(today);
  const a = parseIso(anchor);
  const from = mode === "week" ? mondayOf(anchor) : mondayOf(isoDate(new Date(a.getFullYear(), a.getMonth(), 1)));
  const lastOfMonth = isoDate(new Date(a.getFullYear(), a.getMonth() + 1, 0));
  const to = mode === "week" ? addDays(from, 6) : addDays(mondayOf(lastOfMonth), 6);
  const days = useQuery<CalendarDay[]>("calendar", { from, to });
  const shift = (n: number) => setAnchor(mode === "week" ? addDays(anchor, 7 * n) : isoDate(new Date(a.getFullYear(), a.getMonth() + n, 1)));
  return (
    <Page wide>
      <ScreenHeader title="Calendar" subtitle="What you ate and planned" />
      <div className="grid gap-5 lg:grid-cols-[minmax(0,6fr)_minmax(0,5fr)] lg:items-start">
        <div className="flex flex-col gap-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <Tabs value={mode} onValueChange={(v) => setMode(v as "week" | "month")}>
              <TabsList><TabsTrigger value="week">Week</TabsTrigger><TabsTrigger value="month">Month</TabsTrigger></TabsList>
            </Tabs>
            <div className="flex items-center gap-1">
              <Button variant="ghost" size="icon" aria-label={`Previous ${mode}`} onClick={() => shift(-1)}><ChevronLeft /></Button>
              <span className="min-w-[120px] text-center text-[14px] font-bold">{mode === "week" ? `${shortDate(from)} – ${shortDate(to)}` : monthName(anchor)}</span>
              <Button variant="ghost" size="icon" aria-label={`Next ${mode}`} onClick={() => shift(1)}><ChevronRight /></Button>
              <Button variant="outline" size="sm" onClick={() => { setAnchor(today); setSelected(today); }}>Today</Button>
            </div>
          </div>
          {mode === "week" ? <WeekBars days={days} selected={selected} today={today} onSelect={setSelected} />
            : <MonthGrid days={days} month={a.getMonth()} selected={selected} today={today} onSelect={setSelected} />}
        </div>
        <DayDetails date={selected} today={today} />
      </div>
    </Page>
  );
}
