import * as React from "react";
import { ChevronLeft, ChevronRight, Copy, ShoppingCart, BookOpen } from "lucide-react";
import { engine } from "@/lib/engine";
import { navigate, useRoute } from "@/lib/router";
import { useQuery, useStore } from "@/lib/store";
import { addDays, fmt, longDate, mondayOf, relativeDay, shortDate, weekday, dayNum } from "@/lib/format";
import { cn } from "@/lib/utils";
import type { CalendarDay, Day, Recipe, Slot } from "@/lib/types";
import { MACROS, Page, RangeLine, ScreenHeader, StatusChip } from "@/components/fuel";
import { MealTimeline, copyTo, mutate } from "@/components/entry";
import { MicrosSection } from "@/components/micros";
import { CollapsingOverview } from "@/components/sticky-summary";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";

/* Meal plan (PRD §7.4, Plan.dc.html): week strip, day summary against the goals, the day's meals. */

export function WeekStrip({ week, selected, today, onSelect }: { week: CalendarDay[]; selected: string; today: string; onSelect: (d: string) => void }) {
  return (
    <div role="tablist" aria-label="Days of the week" className="grid grid-cols-7 gap-1.5">
      {week.map((d) => {
        const on = d.date === selected;
        const planned = d.planned?.kcal ?? 0;
        const target = d.zone?.target ?? 0;
        const fill = target > 0 ? Math.min(1, planned / target) : planned > 0 ? 1 : 0;
        return (
          <button key={d.date} role="tab" aria-selected={on} onClick={() => onSelect(d.date)}
            aria-label={`${longDate(d.date)}, ${fmt(planned)} kcal planned`}
            className={cn("flex min-h-16 flex-col items-center gap-1 rounded-[14px] border py-2 transition-colors", on ? "border-accent bg-accent-bg" : "border-line bg-surface hover:bg-bg")}>
            <span className={cn("text-[11px] font-bold", d.date === today ? "text-accent-text" : "text-muted")}>{weekday(d.date)}</span>
            <span className="text-[15px] font-bold">{dayNum(d.date)}</span>
            <span className="h-1 w-[26px] overflow-hidden rounded-[2px] bg-line">
              <span className={cn("block h-full", d.state === "fits" ? "bg-accent" : "bg-fat")} style={{ width: `${fill * 100}%` }} />
            </span>
            <span className="hidden text-[10px] font-bold text-subtle tnum md:block">{planned ? fmt(planned) : "—"}</span>
          </button>
        );
      })}
    </div>
  );
}

/** The week as one compact row for the collapsed overview: weekday, date, and a dot that shows whether the day fits. */
function CompactWeek({ week, selected, today, onSelect }: { week: CalendarDay[]; selected: string; today: string; onSelect: (d: string) => void }) {
  return (
    <div role="tablist" aria-label="Days of the week" className="grid grid-cols-7 gap-1">
      {week.map((d) => {
        const on = d.date === selected;
        const planned = d.planned?.kcal ?? 0;
        return (
          <button key={d.date} role="tab" aria-selected={on} onClick={() => onSelect(d.date)} aria-label={`${longDate(d.date)}, ${fmt(planned)} kcal planned`}
            className={cn("flex h-9 items-center justify-center gap-1 rounded-[10px] border text-[12px] font-bold transition-colors", on ? "border-accent bg-accent-bg" : "border-transparent hover:bg-bg")}>
            <span className={cn(d.date === today ? "text-accent-text" : "text-muted")}>{weekday(d.date).slice(0, 2)}</span>
            <span>{dayNum(d.date)}</span>
            {planned > 0 && <span className={cn("size-1.5 rounded-full", d.state === "fits" ? "bg-accent" : "bg-fat")} />}
          </button>
        );
      })}
    </div>
  );
}

export function DaySummaryCard({ day, collapsedTop }: { day: Day; collapsedTop?: React.ReactNode }) {
  const cal = day.summary.calories;
  const lines = [day.summary.protein, day.summary.fat, day.summary.carbs, day.summary.fiber];
  return (
    <CollapsingOverview summary={day.summary} label="This day's calories and macros" className="flex flex-col gap-4" collapsedTop={collapsedTop}>
      <div className="flex items-center justify-between gap-3">
        <span className="text-[13px] font-semibold text-muted">
          {day.hasEstimates ? "Planned about " : "Planned "}
          <span className="text-[22px] font-extrabold text-ink tnum">{fmt(cal.planned)}</span>
          {cal.zone ? ` / ${fmt(cal.zone.target)} kcal` : " kcal"}
        </span>
        <StatusChip status={cal.planned === 0 ? { tone: "none" } : cal.status} text={cal.planDay} />
      </div>
      <div className="grid grid-cols-2 gap-x-5 gap-y-4">
        {MACROS.map((m, i) => <RangeLine key={m.key} name={m.name} color={m.color} line={{ ...lines[i] }} />)}
      </div>
      <MicrosSection micros={day.micros} />
    </CollapsingOverview>
  );
}

export function Plan() {
  const route = useRoute();
  const today = useStore((s) => s.today);
  const selected = route.params.get("date") ?? today;
  const select = (d: string) => navigate(`/plan?date=${d}`, true);
  const week = useQuery<CalendarDay[]>("week", { date: selected });
  const day = useQuery<Day>("day", { date: selected });
  const slots = useQuery<Slot[]>("slots");
  const [dialog, setDialog] = React.useState<null | "copy" | "template" | "shopping">(null);
  const monday = mondayOf(selected);
  const sunday = addDays(monday, 6);
  const entryIds = day.sections.flatMap((s) => s.entries.map((e) => e.id));
  const offDays = week.filter((d) => d.date >= today && (d.planned?.kcal ?? 0) > 0 && d.state === "off");

  return (
    <Page wide>
      <ScreenHeader
        title="Meal plan"
        subtitle={relativeDay(selected, today)}
        right={
          <div className="flex items-center gap-1">
            <Button variant="ghost" size="icon" aria-label="Previous week" onClick={() => select(addDays(selected, -7))}><ChevronLeft /></Button>
            <span className="min-w-[96px] text-center text-[13px] font-bold">{shortDate(monday)} – {shortDate(sunday)}</span>
            <Button variant="ghost" size="icon" aria-label="Next week" onClick={() => select(addDays(selected, 7))}><ChevronRight /></Button>
            {!week.some((d) => d.date === today) && <Button variant="outline" size="sm" onClick={() => select(today)}>Today</Button>}
          </div>
        }
      />
      <WeekStrip week={week} selected={selected} today={today} onSelect={select} />
      {offDays.length > 0 && (
        <p className="rounded-[12px] bg-warn-bg px-3 py-2 text-[12px] font-semibold text-warn">
          {offDays.length} upcoming {offDays.length === 1 ? "day doesn't" : "days don't"} fit the current calorie zone: {offDays.map((d) => weekday(d.date)).join(", ")}
        </p>
      )}
      <DaySummaryCard day={day} collapsedTop={<CompactWeek week={week} selected={selected} today={today} onSelect={select} />} />
      <div className="grid grid-cols-3 gap-2">
        <Button variant="outline" onClick={() => setDialog("copy")} disabled={!entryIds.length}><Copy /> Copy day</Button>
        <Button variant="outline" onClick={() => setDialog("template")}><BookOpen /> Use recipe</Button>
        <Button variant="secondary" onClick={() => setDialog("shopping")}><ShoppingCart /> Shopping</Button>
      </div>
      <section className="flex flex-col gap-3">
        <h2 className="text-[17px] font-extrabold">{longDate(selected)}</h2>
        <MealTimeline sections={day.sections} date={selected} today={today} slots={slots} />
      </section>
      {dialog === "copy" && <CopyDayDialog from={selected} today={today} entryIds={entryIds} onClose={() => setDialog(null)} />}
      {dialog === "template" && <TemplateDialog date={selected} slots={slots} onClose={() => setDialog(null)} />}
      {dialog === "shopping" && <ShoppingDialog monday={monday} onClose={() => setDialog(null)} />}
    </Page>
  );
}

export function CopyDayDialog({ from, today, entryIds, onClose }: { from: string; today: string; entryIds: string[]; onClose: () => void }) {
  const [to, setTo] = React.useState(from < today ? today : addDays(from, 1));
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <DialogHeader><DialogTitle>Copy {relativeDay(from, today).toLowerCase()} to…</DialogTitle></DialogHeader>
        <div className="grid gap-1.5"><Label htmlFor="copy-to">Day</Label><Input id="copy-to" type="date" value={to} onChange={(e) => setTo(e.target.value)} /></div>
        <p className="text-[12px] font-semibold text-muted">{entryIds.length} entries are copied as planned (not eaten). Recipes become new copies.</p>
        <DialogFooter>
          <Button variant="outline" onClick={onClose}>Cancel</Button>
          <Button disabled={!to} onClick={() => { copyTo(entryIds, to, undefined, `Copied ${entryIds.length} entries to ${shortDate(to)}`); onClose(); }}>Copy</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

function TemplateDialog({ date, slots, onClose }: { date: string; slots: Slot[]; onClose: () => void }) {
  const recipes = useQuery<Recipe[]>("recipes", {});
  const [slot, setSlot] = React.useState(() => engine.query<string>("defaultSlot", { time: "12:00" }));
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent className="max-h-[80dvh] overflow-y-auto">
        <DialogHeader><DialogTitle>Plan a recipe</DialogTitle></DialogHeader>
        <Select value={slot} onValueChange={setSlot}>
          <SelectTrigger aria-label="Meal"><SelectValue /></SelectTrigger>
          <SelectContent>{slots.filter((s) => s.enabled).map((s) => <SelectItem key={s.id} value={s.id}>{s.name}</SelectItem>)}</SelectContent>
        </Select>
        <div className="flex flex-col">
          {recipes.length === 0 && <p className="py-4 text-center text-[13px] font-semibold text-muted">No recipes yet.</p>}
          {recipes.map((r) => (
            <button key={r.id} className="flex items-center justify-between gap-3 rounded-[12px] px-2 py-2.5 text-left hover:bg-bg"
              onClick={() => { mutate("addRecipe", { date, slotId: slot, recipeId: r.id }, `${r.name} planned`); onClose(); }}>
              <span className="truncate text-[14px] font-bold">{r.name}</span>
              <span className="shrink-0 text-[12px] font-semibold text-muted tnum">{fmt(r.numbers.kcal)} kcal</span>
            </button>
          ))}
        </div>
      </DialogContent>
    </Dialog>
  );
}

/** Grams per food over the week's entries that aren't eaten yet (PRD §7.4 v1 stub). */
function ShoppingDialog({ monday, onClose }: { monday: string; onClose: () => void }) {
  const version = useStore((s) => s.version);
  const totals = React.useMemo(() => {
    const m = new Map<string, number>();
    for (let i = 0; i < 7; i++) {
      const d = engine.query<Day>("day", { date: addDays(monday, i) });
      d.sections.forEach((s) => s.entries.filter((e) => !e.eaten).forEach((e) => e.portions.forEach((p) => {
        const name = p.brand ? `${p.name} (${p.brand})` : p.name;
        m.set(name, (m.get(name) ?? 0) + p.grams);
      })));
    }
    return [...m.entries()].sort((a, b) => a[0].localeCompare(b[0]));
  }, [monday, version]);
  const text = totals.map(([n, g]) => `${n}: ${fmt(g)} g`).join("\n");
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent className="max-h-[80dvh] overflow-y-auto">
        <DialogHeader><DialogTitle>Shopping list · week of {shortDate(monday)}</DialogTitle></DialogHeader>
        {totals.length === 0 && <p className="text-[13px] font-semibold text-muted">Nothing planned that isn't eaten yet.</p>}
        <div className="flex flex-col gap-1.5">
          {totals.map(([n, g]) => (
            <div key={n} className="flex justify-between gap-3 text-[13px]"><span>{n}</span><span className="font-bold tnum">{fmt(g)} g</span></div>
          ))}
        </div>
        <DialogFooter>
          {totals.length > 0 && <Button variant="outline" onClick={() => navigator.clipboard?.writeText(text)}>Copy as text</Button>}
          <Button onClick={onClose}>Done</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
