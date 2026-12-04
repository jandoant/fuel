import * as React from "react";
import { Check } from "lucide-react";
import { toast } from "sonner";
import { cn } from "@/lib/utils";
import { engine } from "@/lib/engine";
import { store, useQuery, useStore } from "@/lib/store";
import { fmt, relativeDay } from "@/lib/format";
import type { Entry, Numbers, PortionDraft, Slot } from "@/lib/types";
import { MacroText } from "./fuel";
import { AmountStepper } from "./entry";
import { EatenSwitch, Effect } from "./add-food";
import { Badge } from "./ui/badge";
import { Button } from "./ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "./ui/dialog";

/**
 * Copy preview (decision #65): copying one entry, to or from another day, shows its foods with the copied amounts
 * prefilled and editable, and the effect on the target day, like adding a food. Nothing is written until "Copy".
 * The copy is a new entry with its own ingredients; the source and any recipe template stay unchanged.
 */
export function CopyPreviewDialog({ entry, toDate, toSlot, onClose, onDone }: {
  entry: Entry; toDate: string; toSlot: string; onClose: () => void; onDone?: () => void;
}) {
  const today = useStore((s) => s.today);
  const slots = useQuery<Slot[]>("slots");
  const [portions, setPortions] = React.useState<PortionDraft[]>(() => entry.portions.map((p) => ({ foodId: p.foodId, unitId: p.unitId, amount: p.amount })));
  const [eaten, setEaten] = React.useState(toDate < today);
  const kept = portions.filter((p) => p.amount > 0);
  const numbers = engine.query<Numbers>("portion", { portions: kept });
  const isRecipe = entry.kind === "RECIPE";
  const slotName = slots.find((s) => s.id === toSlot)?.name ?? "";
  const day = relativeDay(toDate, today);

  const copy = () => {
    const c = store.mutate("copyEntries", { entryIds: [entry.id], toDate, toSlot, portions: kept, eaten });
    if (c.error) { toast.error(c.error); return; }
    toast(`Copied ${entry.title} to ${slotName.toLowerCase()} · ${day.toLowerCase()}${eaten ? " · eaten" : ""}`, {
      action: { label: "Undo", onClick: () => store.mutate("deleteEntries", { entryIds: c.ids }) },
    });
    onClose();
    onDone?.();
  };

  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent className="max-h-[90dvh] gap-3.5 overflow-y-auto md:max-w-lg">
        <DialogHeader>
          <DialogTitle className="flex items-center gap-2 truncate">Copy {entry.title}{isRecipe && <Badge variant="recipe">RECIPE</Badge>}</DialogTitle>
          <DialogDescription className="truncate">To {slotName.toLowerCase()} · {day}</DialogDescription>
        </DialogHeader>
        <div className={cn("flex flex-col", isRecipe && "rounded-[16px] bg-bg px-3 py-1")}>
          {entry.portions.map((p, i) => (
            <div key={p.id} className={cn("flex flex-col gap-1.5", isRecipe && "border-b border-line-2 py-2.5 last:border-b-0")}>
              {isRecipe && (
                <div className="flex items-center justify-between gap-2">
                  <span className="truncate text-[13px] font-bold">{p.name}</span>
                  <button aria-label={`Leave out ${p.name}`} onClick={() => setPortions(portions.map((q, j) => (j === i ? { ...q, amount: q.amount === 0 ? p.amount : 0 } : q)))}
                    className={cn("text-[11px] font-bold", portions[i].amount === 0 ? "text-accent-text" : "text-faint hover:text-danger")}>
                    {portions[i].amount === 0 ? "left out" : "leave out"}
                  </button>
                </div>
              )}
              {portions[i].amount > 0 && (
                <AmountStepper foodId={p.foodId} unitId={portions[i].unitId} amount={portions[i].amount} units={p.units} name={p.name} commitDelay={150}
                  onChange={(u, a) => setPortions(portions.map((q, j) => (j === i ? { ...q, unitId: u, amount: a } : q)))} />
              )}
            </div>
          ))}
        </div>
        {isRecipe && (
          <div className="flex items-baseline justify-between px-1">
            <span className="text-[13px] font-extrabold">{fmt(numbers.kcal)} kcal</span>
            <MacroText n={numbers} />
          </div>
        )}
        <Effect date={toDate} portions={kept} />
        <EatenSwitch eaten={eaten} setEaten={setEaten} />
        <div className="flex gap-2 pt-1">
          <Button variant="ghost" size="lg" onClick={onClose}>Cancel</Button>
          <Button size="lg" className="flex-1" disabled={!kept.length} onClick={copy}><Check /> Copy · {fmt(numbers.kcal)} kcal</Button>
        </div>
      </DialogContent>
    </Dialog>
  );
}
