import * as React from "react";
import { ChevronDown, Copy, CopyPlus, Dumbbell, History, Ellipsis, Moon, MoveRight, Plus, Sun, Sunrise, Cookie, Trash2, Waves, X } from "lucide-react";
import { toast } from "sonner";
import { cn } from "@/lib/utils";
import { engine } from "@/lib/engine";
import { store } from "@/lib/store";
import { addDays, fmt, relativeDay } from "@/lib/format";
import type { AmountResult, Entry, Portion, Section, Slot, Unit } from "@/lib/types";
import { MacroText, RoundCheck } from "./fuel";
import { CopyPreviewDialog } from "./copy-preview";
import { CopyFromDialog } from "./copy-from";
import { useShell } from "./shell-context";
import { Badge } from "./ui/badge";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "./ui/select";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuSeparator, DropdownMenuTrigger } from "./ui/dropdown-menu";
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from "./ui/dialog";
import { Button } from "./ui/button";
import { Input } from "./ui/input";
import { Label } from "./ui/label";

/* Plan entries: the timeline of meals, entry cards with inline editing, and the amount stepper (PRD §7.1, §7.13). */

export function mutate(name: string, args: object, okText?: string) {
  const c = store.mutate(name, args);
  if (c.error) toast.error(c.error);
  else if (okText) toast(okText);
  return c;
}

/** Compact stepper (−, typeable field, +) with the unit dropdown and grams hint. Maths comes from the engine. */
export function AmountStepper({
  foodId, unitId, amount, units, onChange, name, className, commitDelay = 500,
}: {
  foodId: string; unitId: string; amount: number; units: Unit[]; name: string; className?: string; commitDelay?: number;
  onChange: (unitId: string, amount: number) => void;
}) {
  const info = React.useMemo(() => engine.query<AmountResult>("amount", { foodId, unitId, amount }), [foodId, unitId, amount]);
  const [text, setText] = React.useState(info?.info.text ?? "");
  const [focused, setFocused] = React.useState(false);
  const timer = React.useRef<ReturnType<typeof setTimeout> | null>(null);
  React.useEffect(() => { if (!focused && info) setText(info.info.text); }, [info, focused]);
  if (!info) return null;
  const op = (o: string, extra: object = {}) => {
    const r = engine.query<AmountResult>("amount", { foodId, unitId, amount, op: o, ...extra });
    if (r?.valid) { onChange(r.unitId, r.info.amount); setText(r.info.text); }
    return r;
  };
  const typed = (t: string) => {
    setText(t);
    if (timer.current) clearTimeout(timer.current);
    timer.current = setTimeout(() => {
      const r = engine.query<AmountResult>("amount", { foodId, unitId, amount, op: "typed", text: t });
      if (r?.valid && r.info.amount !== amount) onChange(r.unitId, r.info.amount);
    }, commitDelay);
  };
  const blur = () => {
    setFocused(false);
    if (timer.current) { clearTimeout(timer.current); timer.current = null; }
    const r = engine.query<AmountResult>("amount", { foodId, unitId, amount, op: "typed", text });
    if (r?.valid && r.info.amount !== amount) onChange(r.unitId, r.info.amount);
    else setText(info.info.text);
  };
  return (
    <div className={cn("flex min-w-0 items-center gap-2", className)}>
      <div className="flex shrink-0 items-center overflow-hidden rounded-[8px] border border-input bg-surface">
        <button type="button" onClick={() => op("dec")} disabled={!info.info.canDec} aria-label={`Less ${name}`}
          className="h-8 w-[30px] bg-bg text-[16px] leading-none disabled:opacity-40">−</button>
        <input
          type="text" inputMode="decimal" value={text} aria-label={`Amount of ${name}`}
          onChange={(e) => typed(e.target.value)} onFocus={(e) => { setFocused(true); e.target.select(); }} onBlur={blur}
          onKeyDown={(e) => { if (e.key === "Enter") (e.target as HTMLInputElement).blur(); }}
          className="h-8 w-12 border-x border-line bg-surface text-center text-[13px] font-bold tnum outline-none"
        />
        <button type="button" onClick={() => op("inc")} disabled={!info.info.canInc} aria-label={`More ${name}`}
          className="h-8 w-[30px] bg-bg text-[16px] leading-none disabled:opacity-40">+</button>
      </div>
      <Select value={unitId} onValueChange={(to) => op("convert", { toUnitId: to })}>
        <SelectTrigger size="sm" aria-label={`Serving size for ${name}`} className="min-w-0 flex-1"><SelectValue /></SelectTrigger>
        <SelectContent>
          {units.map((u) => <SelectItem key={u.id} value={u.id}>{u.name}</SelectItem>)}
        </SelectContent>
      </Select>
      <span className="min-w-[46px] shrink-0 text-right text-[11px] font-semibold text-muted tnum">{info.info.gramsHint}</span>
    </div>
  );
}

const SLOT_ICON: Record<string, React.ComponentType<{ className?: string }>> = {
  breakfast: Sunrise, lunch: Sun, dinner: Moon, snacks: Cookie, extra: Dumbbell,
};

function PortionRow({ entry, p, showName }: { entry: Entry; p: Portion; showName: boolean }) {
  return (
    <div className="flex flex-col gap-1.5 border-b border-line-2 py-2 last:border-b-0">
      {showName && (
        <div className="flex items-baseline justify-between gap-2">
          <span className="flex min-w-0 items-center gap-1.5">
            <span className="grid size-[18px] shrink-0 place-items-center rounded-[5px] bg-line-2"><span className="size-2 rounded-full border-2 border-subtle" /></span>
            <span className="truncate text-[12px] font-bold">{p.name}</span>
            {!p.hasEnergy && <Badge variant="warning">kcal missing</Badge>}
          </span>
          <span className="flex shrink-0 items-center gap-2">
            <MacroText n={p.numbers} kcal />
            <button aria-label={`Remove ${p.name}`} onClick={() => mutate("removeIngredient", { entryId: entry.id, ingredientId: p.id })}
              className="grid size-6 place-items-center rounded-full text-faint hover:bg-line-2 hover:text-danger"><X className="size-3.5" /></button>
          </span>
        </div>
      )}
      <AmountStepper
        foodId={p.foodId} unitId={p.unitId} amount={p.amount} units={p.units} name={p.name}
        onChange={(unitId, amount) => mutate("updatePortion", { entryId: entry.id, ingredientId: p.id, unitId, amount })}
      />
    </div>
  );
}

export function EntryCard({ entry, today, slots, readOnly }: { entry: Entry; today: string; slots: Slot[]; readOnly?: boolean }) {
  const [open, setOpen] = React.useState(false);
  const [move, setMove] = React.useState<null | "move" | "copy">(null);
  // Copying one entry opens the copy preview with its amounts prefilled (decision #65).
  const [preview, setPreview] = React.useState<{ toDate: string; toSlot: string } | null>(null);
  const { openAddFood } = useShell();
  const isRecipe = entry.kind === "RECIPE";
  const del = () => deleteWithUndo([entry.id], `${entry.title} deleted`);
  return (
    <div className={cn("flex flex-col rounded-[18px] border-[1.5px]", entry.eaten ? "border-transparent bg-surface shadow-soft" : "border-dashed border-dashed bg-transparent")}>
      <div className="flex min-h-[52px] items-center gap-0.5 py-0.5 pl-0.5 pr-2.5">
        <RoundCheck checked={entry.eaten} label={`${entry.title} eaten`} onChange={(v) => mutate("setEaten", { entryId: entry.id, eaten: v })} />
        <button onClick={() => setOpen(!open)} aria-expanded={open} className="flex min-h-12 min-w-0 flex-1 items-center gap-2 text-left">
          <span className="flex min-w-0 flex-1 flex-col gap-0.5">
            <span className="flex min-w-0 items-center gap-1.5">
              <span className="truncate text-[14px] font-bold">{entry.title}</span>
              {isRecipe && <Badge variant="recipe">RECIPE</Badge>}
              {entry.edited && <Badge variant="outline">edited</Badge>}
              {entry.estimate && <Badge variant="neutral">~ uncertain</Badge>}
            </span>
            <span className="flex min-w-0 items-baseline gap-2 text-[11px] font-bold text-muted">
              <span className="min-w-0 truncate">{entry.amountText}</span>
              <MacroText n={entry.numbers} />
            </span>
          </span>
          <span className="shrink-0 text-[14px] font-extrabold tnum">{entry.missingValues ? "?" : (entry.estimate ? "~" : "") + fmt(entry.numbers.kcal)}</span>
          <ChevronDown className={cn("size-3.5 shrink-0 text-faint transition-transform", open && "rotate-180")} strokeWidth={2.5} />
        </button>
      </div>
      {open && (
        <div className={cn("flex flex-col rounded-b-[18px] border-t border-line-2 px-3 pb-2 pl-3.5", entry.eaten ? "" : "bg-surface/60")}>
          {isRecipe && (
            <p className="pt-2 text-[11px] leading-snug text-recipe"><span className="font-bold">Your copy of the recipe.</span> Changes apply only to this entry, not to the template.</p>
          )}
          {!readOnly && entry.portions.map((p) => <PortionRow key={p.id} entry={entry} p={p} showName={isRecipe} />)}
          <div className="flex flex-wrap items-center justify-between gap-1 pt-1">
            <div className="flex flex-wrap items-center gap-1">
              {isRecipe && (
                <Button variant="link" size="sm" className="text-recipe" onClick={() => openAddFood({ kind: "entry", entryId: entry.id, date: entry.date, title: entry.title })}>
                  <Plus /> Add ingredient
                </Button>
              )}
              {isRecipe && entry.edited && entry.templateId && (
                <Button variant="link" size="sm" className="text-muted" onClick={() => mutate("saveEntryToTemplate", { entryId: entry.id }, "Template updated. Other planned entries keep their own copies.")}>
                  Save changes to template…
                </Button>
              )}
            </div>
            <DropdownMenu>
              <DropdownMenuTrigger asChild>
                <Button variant="ghost" size="iconSm" aria-label={`More actions for ${entry.title}`}><Ellipsis /></Button>
              </DropdownMenuTrigger>
              <DropdownMenuContent align="end">
                <DropdownMenuItem onSelect={() => mutate("setEstimate", { entryId: entry.id, estimate: !entry.estimate })}>
                  <Waves /> {entry.estimate ? "Not uncertain" : "Mark uncertain (±30 %)"}
                </DropdownMenuItem>
                {entry.date !== today && (
                  <DropdownMenuItem onSelect={() => setPreview({ toDate: today, toSlot: entry.slotId })}><Copy /> Copy to today</DropdownMenuItem>
                )}
                <DropdownMenuItem onSelect={() => setMove("copy")}><Copy /> Copy to…</DropdownMenuItem>
                <DropdownMenuItem onSelect={() => setMove("move")}><MoveRight /> Move to…</DropdownMenuItem>
                <DropdownMenuSeparator />
                <DropdownMenuItem variant="destructive" onSelect={del}><Trash2 /> Delete</DropdownMenuItem>
              </DropdownMenuContent>
            </DropdownMenu>
          </div>
        </div>
      )}
      {move && <MoveDialog mode={move} entryIds={[entry.id]} date={entry.date} slotId={entry.slotId} slots={slots} today={today} onClose={() => setMove(null)} title={entry.title}
        onCopyOne={(toDate, toSlot) => setPreview({ toDate, toSlot })} />}
      {preview && <CopyPreviewDialog entry={entry} toDate={preview.toDate} toSlot={preview.toSlot} onClose={() => setPreview(null)} />}
    </div>
  );
}

/** Deletes entries with an Undo that writes their rows back exactly as they were. */
export function deleteWithUndo(entryIds: string[], label: string) {
  const snapshot = engine.mutate("snapshotEntries", { entryIds }, Date.now());
  const c = mutate("deleteEntries", { entryIds });
  if (!c.error) toast(label, { action: { label: "Undo", onClick: () => store.write(snapshot) } });
}

export function copyTo(entryIds: string[], toDate: string, toSlot?: string, label?: string) {
  const c = store.mutate("copyEntries", { entryIds, toDate, toSlot });
  if (c.error) { toast.error(c.error); return; }
  toast(label ?? `Copied to ${relativeDay(toDate, store.getState().today).toLowerCase()}`, {
    action: { label: "Undo", onClick: () => store.mutate("deleteEntries", { entryIds: c.ids }) },
  });
}

export function MoveDialog({
  mode, entryIds, date, slotId, slots, today, onClose, title, onCopyOne,
}: {
  mode: "move" | "copy"; entryIds: string[]; date: string; slotId?: string; slots: Slot[]; today: string; onClose: () => void; title: string;
  /** Copying a single entry: hand the picked day and meal to the copy preview instead of copying straight away. */
  onCopyOne?: (toDate: string, toSlot: string) => void;
}) {
  const [to, setTo] = React.useState(mode === "copy" && date !== today ? today : addDays(date, 1));
  const [slot, setSlot] = React.useState(slotId ?? "keep");
  const go = () => {
    if (mode === "move") {
      entryIds.forEach((id) => mutate("moveEntry", { entryId: id, date: to, slotId: slot === "keep" ? slotId : slot }));
      toast(`Moved to ${relativeDay(to, today).toLowerCase()}`);
    } else if (onCopyOne && entryIds.length === 1) {
      onClose();
      onCopyOne(to, slot === "keep" ? slotId ?? "" : slot);
      return;
    } else copyTo(entryIds, to, slot === "keep" ? undefined : slot);
    onClose();
  };
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <DialogHeader><DialogTitle>{mode === "move" ? "Move" : "Copy"} {title}</DialogTitle></DialogHeader>
        <div className="grid gap-3">
          <div className="grid gap-1.5"><Label htmlFor="move-date">Day</Label><Input id="move-date" type="date" value={to} onChange={(e) => setTo(e.target.value)} /></div>
          <div className="grid gap-1.5">
            <Label>Meal</Label>
            <Select value={slot} onValueChange={setSlot}>
              <SelectTrigger><SelectValue /></SelectTrigger>
              <SelectContent>
                {!slotId && <SelectItem value="keep">Keep each meal</SelectItem>}
                {slots.filter((s) => s.enabled).map((s) => <SelectItem key={s.id} value={s.id}>{s.name}</SelectItem>)}
              </SelectContent>
            </Select>
          </div>
        </div>
        <DialogFooter>
          <Button variant="outline" onClick={onClose}>Cancel</Button>
          <Button onClick={go} disabled={!to}>{mode === "move" ? "Move" : "Copy"}</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

const iconClass = (s: Section) =>
  cn("grid size-8 shrink-0 place-items-center rounded-[12px] transition hover:ring-2 hover:ring-accent-soft active:scale-95",
    s.complete ? "bg-accent text-white" : "bg-surface text-muted shadow-soft");

/** Meal sections as a timeline (time-of-day icons turn green when every entry of the meal is eaten). */
export function MealTimeline({ sections, date, today, slots, compact }: { sections: Section[]; date: string; today: string; slots: Slot[]; compact?: boolean }) {
  const { openAddFood } = useShell();
  // A meal's icon copies every entry of that meal to another day and/or meal (decision #64), or copies a meal of
  // another day into this one (decision #67). With entries it opens a menu with both; an empty meal goes straight
  // to "copy from".
  const [copyMeal, setCopyMeal] = React.useState<Section | null>(null);
  const [copyFrom, setCopyFrom] = React.useState<Section | null>(null);
  return (
    <div className="flex flex-col">
      {copyMeal && (
        <MoveDialog mode="copy" entryIds={copyMeal.entries.map((e) => e.id)} date={date} slotId={copyMeal.slot.id} slots={slots}
          today={today} title={copyMeal.slot.name} onClose={() => setCopyMeal(null)} />
      )}
      {copyFrom && <CopyFromDialog date={date} slotId={copyFrom.slot.id} slotName={copyFrom.slot.name} today={today} onClose={() => setCopyFrom(null)} />}
      {sections.map((s, i) => {
        const Icon = SLOT_ICON[s.slot.id] ?? (s.slot.isExtra ? Dumbbell : Cookie);
        const last = i === sections.length - 1;
        return (
          <div key={s.slot.id} className="grid grid-cols-[32px_minmax(0,1fr)] gap-x-2.5">
            <div className="flex flex-col items-center">
              {s.entries.length > 0 ? (
                <DropdownMenu>
                  <DropdownMenuTrigger asChild>
                    <button aria-label={`Copy ${s.slot.name}`} title={`Copy ${s.slot.name}`} className={iconClass(s)}>
                      <Icon className="size-[17px]" />
                    </button>
                  </DropdownMenuTrigger>
                  <DropdownMenuContent align="start">
                    <DropdownMenuItem onSelect={() => setCopyMeal(s)}><CopyPlus /> Copy {s.slot.name.toLowerCase()} to another day</DropdownMenuItem>
                    <DropdownMenuItem onSelect={() => setCopyFrom(s)}><History /> Copy a meal from another day</DropdownMenuItem>
                  </DropdownMenuContent>
                </DropdownMenu>
              ) : (
                <button onClick={() => setCopyFrom(s)} aria-label={`Copy a meal from another day into ${s.slot.name}`}
                  title={`Copy a meal from another day into ${s.slot.name}`} className={iconClass(s)}>
                  <Icon className="size-[17px]" />
                </button>
              )}
              {!last && <span className={cn("mt-1 w-0.5 flex-1 rounded-full", s.complete ? "bg-accent-soft" : "bg-track")} />}
            </div>
            <div className={cn("flex min-w-0 flex-col gap-2", compact ? "pb-4" : "pb-[18px]")}>
              <div className="flex items-baseline justify-between pt-1.5">
                <span className="text-[15px] font-extrabold">{s.slot.name}</span>
                <span className="text-[12px] font-bold text-muted tnum">{s.estimate ? "~" : ""}{fmt(s.kcal)} kcal</span>
              </div>
              {s.entries.map((e) => <EntryCard key={e.id} entry={e} today={today} slots={slots} />)}
              <button onClick={() => openAddFood({ kind: "plan", date, slotId: s.slot.id })}
                className="flex items-center gap-2.5 rounded-[18px] border-[1.5px] border-dashed border-dashed px-3 py-2 text-[13px] font-bold text-muted hover:bg-surface/60">
                <span className="grid size-[26px] place-items-center rounded-full bg-surface"><Plus className="size-3.5 text-ink" strokeWidth={2.5} /></span>
                Add to {s.slot.name.toLowerCase()}
              </button>
            </div>
          </div>
        );
      })}
    </div>
  );
}
