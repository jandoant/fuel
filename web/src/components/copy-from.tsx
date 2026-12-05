import * as React from "react";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { cn } from "@/lib/utils";
import { useQuery } from "@/lib/store";
import { addDays, fmt, relativeDay } from "@/lib/format";
import type { Day, Section } from "@/lib/types";
import { copyTo } from "./entry";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "./ui/dialog";
import { Button } from "./ui/button";

/**
 * "Copy a meal from another day" (decision #67): step through days (starting the day before the target day), pick
 * one of that day's meals (the same meal when it has entries) and copy all of its entries into the meal whose icon
 * was tapped. Copies are planned, not eaten, and are written at once with Undo, like copying a meal to another day.
 */
export function CopyFromDialog({ date, slotId, slotName, today, onClose }: { date: string; slotId: string; slotName: string; today: string; onClose: () => void }) {
  const [day, setDay] = React.useState(() => addDays(date, -1));
  const [picked, setPicked] = React.useState<string | null>(null);
  const d = useQuery<Day>("day", { date: day });
  const meals = d.sections.filter((s) => s.entries.length);
  const selected: Section | undefined = meals.find((s) => s.slot.id === picked) ?? meals.find((s) => s.slot.id === slotId) ?? meals[0];
  const step = (n: number) => { setDay(addDays(day, n)); setPicked(null); };
  const go = () => {
    if (!selected) return;
    copyTo(selected.entries.map((e) => e.id), date, slotId,
      `Copied ${selected.slot.name.toLowerCase()} of ${relativeDay(day, today).toLowerCase()} to ${slotName.toLowerCase()}`);
    onClose();
  };
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Copy into {slotName}</DialogTitle>
          <DialogDescription>{relativeDay(date, today)} · pick a meal from another day</DialogDescription>
        </DialogHeader>
        <div className="flex flex-col gap-1">
          <div className="flex items-center gap-1">
            <Button variant="ghost" size="icon" aria-label="Previous day" onClick={() => step(-1)}><ChevronLeft /></Button>
            <span className="flex-1 text-center text-[14px] font-extrabold">{relativeDay(day, today)}</span>
            <Button variant="ghost" size="icon" aria-label="Next day" onClick={() => step(1)}><ChevronRight /></Button>
          </div>
          {!meals.length && <p className="px-3 py-6 text-center text-[13px] font-semibold text-muted">Nothing planned on that day.</p>}
          <div role="radiogroup" aria-label="Meal to copy" className="flex max-h-[50vh] flex-col gap-1 overflow-y-auto">
            {meals.map((s) => {
              const on = s.slot.id === selected?.slot.id;
              return (
                <button key={s.slot.id} role="radio" aria-checked={on} onClick={() => setPicked(s.slot.id)}
                  className={cn("flex w-full flex-col rounded-[14px] px-3 py-2.5 text-left transition", on ? "bg-accent-bg" : "hover:bg-bg")}>
                  <span className="flex items-baseline justify-between gap-2">
                    <span className={cn("text-[14px] font-extrabold", on && "text-accent-text")}>{s.slot.name}</span>
                    <span className="text-[13px] font-extrabold tnum">{s.estimate ? "~" : ""}{fmt(s.kcal)} kcal</span>
                  </span>
                  <span className="line-clamp-2 text-[12px] font-semibold text-muted">{s.entries.map((e) => e.title).join(", ")}</span>
                </button>
              );
            })}
          </div>
          <p className="px-1 pt-1 text-[12px] font-semibold text-muted">Copies are planned, not eaten. Tick them when you eat them.</p>
        </div>
        <DialogFooter>
          <Button variant="outline" onClick={onClose}>Cancel</Button>
          <Button onClick={go} disabled={!selected}>{selected ? `Copy · ${fmt(selected.kcal)} kcal` : "Copy"}</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
