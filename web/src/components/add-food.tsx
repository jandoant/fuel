import * as React from "react";
import { ArrowLeft, Barcode, Check, ChevronDown, ChevronLeft, ChevronRight, Globe, Heart, Loader2, Mic, MicOff, Plus, Search, ShieldCheck, Sparkles, Trash2 } from "lucide-react";
import { toast } from "sonner";
import { cn } from "@/lib/utils";
import { engine } from "@/lib/engine";
import { store, useQuery, useStore } from "@/lib/store";
import { navigate } from "@/lib/router";
import { addDays, fmt, relativeDay, signed } from "@/lib/format";
import { offProduct, offSearch } from "@/lib/off";
import { useVoice } from "@/lib/voice";
import type { Day, Entry, Food, FoodDetail, ListItem, Numbers, OffItem, PortionDraft, Recipe, SettingsView, Slot, Summary, VoiceItem } from "@/lib/types";
import { Legend, MACROS, MacroText, StatusChip } from "./fuel";
import { AmountStepper } from "./entry";
import { ValueIssues } from "./value-check";
import { CopyPreviewDialog } from "./copy-preview";
import type { AddTarget } from "./shell-context";
import { Sheet, SheetContent, SheetDescription, SheetTitle } from "./ui/sheet";
import { Button } from "./ui/button";
import { Input } from "./ui/input";
import { Switch } from "./ui/switch";
import { Badge } from "./ui/badge";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "./ui/select";
import { Textarea } from "./ui/textarea";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "./ui/dialog";

/*
 * "Add food" (PRD §7.2): search own foods and recipes, Open Food Facts, a barcode typed in, or a German sentence
 * spoken into the microphone. Nothing is logged until the portion (or the voice review list) is confirmed.
 */

type Step =
  | { kind: "list" }
  | { kind: "food"; foodId: string }
  | { kind: "recipe"; recipeId: string }
  | { kind: "voice" };

const TABS = [
  { id: "recent", label: "Recent" },
  { id: "favorites", label: "Favorites" },
  { id: "mine", label: "My foods" },
  { id: "recipes", label: "Recipes" },
  { id: "all", label: "All" },
  { id: "days", label: "Other days" },
] as const;

export function AddFoodSheet({ target, voice, onClose }: { target: AddTarget; voice?: boolean; onClose: () => void }) {
  return (
    <Sheet open onOpenChange={(o) => !o && onClose()}>
      <SheetContent side="bottom" className="md:w-[600px] md:h-[min(760px,86dvh)] h-[92dvh]" aria-describedby={undefined}>
        <AddFoodBody target={target} voice={voice} onDone={onClose} onLeave={onClose}
          Title={SheetTitle} Description={SheetDescription} headerClass="pr-14" />
      </SheetContent>
    </Sheet>
  );
}

/** What the docked panel is asked to do from outside: switch meal, or start voice entry. */
export interface DockRequest { slotId?: string; voice?: boolean; n: number }

/**
 * Split screen on tablet and desktop: "Add food" stays open beside Today or the meal plan, always aimed at the day
 * on the left. Adding returns to the search so the next food can follow straight away.
 */
export function AddFoodPanel({ date, defaultSlotId, request }: { date: string; defaultSlotId: string; request: DockRequest | null }) {
  const [slotId, setSlotId] = React.useState(defaultSlotId);
  const [reset, setReset] = React.useState(0);
  const [voice, setVoice] = React.useState(false);
  React.useEffect(() => {
    if (!request) return;
    if (request.slotId) setSlotId(request.slotId);
    setVoice(!!request.voice);
    setReset((n) => n + 1);
  }, [request]);
  const target: AddTarget = { kind: "plan", date, slotId };
  return (
    <aside aria-label="Add food" className="flex h-full flex-col border-l border-line bg-surface">
      <AddFoodBody key={reset} target={target} voice={voice} onSlot={setSlotId}
        onDone={() => { setVoice(false); setReset((n) => n + 1); }} onLeave={() => {}}
        Title={PanelTitle} Description={PanelDescription} headerClass="pt-4" />
    </aside>
  );
}

const PanelTitle = ({ className, children }: { className?: string; children?: React.ReactNode }) => <h2 className={cn("text-[17px] font-extrabold", className)}>{children}</h2>;
const PanelDescription = ({ className, children }: { className?: string; children?: React.ReactNode }) => <p className={cn("text-[13px] font-semibold text-muted", className)}>{children}</p>;

type TextComp = (p: { className?: string; children?: React.ReactNode }) => React.ReactNode;

function AddFoodBody({ target, voice, onDone, onLeave, onSlot, Title, Description, headerClass }: {
  target: AddTarget; voice?: boolean; onDone: () => void; onLeave: () => void; onSlot?: (id: string) => void;
  Title: TextComp; Description: TextComp; headerClass?: string;
}) {
  const [step, setStep] = React.useState<Step>(voice ? { kind: "voice" } : { kind: "list" });
  const [quick, setQuick] = React.useState<ListItem | null>(null);
  // "Other days" tab: an entry of another day to copy into this meal (decision #65).
  const [copyFrom, setCopyFrom] = React.useState<Entry | null>(null);
  const [ownSlot, setOwnSlot] = React.useState(target.kind === "plan" ? target.slotId : "");
  const slotId = onSlot && target.kind === "plan" ? target.slotId : ownSlot;
  const setSlotId = onSlot ?? setOwnSlot;
  const today = useStore((s) => s.today);
  const slots = useQuery<Slot[]>("slots").filter((s) => s.enabled);
  const recipesAllowed = target.kind === "plan";
  const date = target.kind === "plan" || target.kind === "entry" ? target.date : today;
  const slotName = slots.find((s) => s.id === slotId)?.name ?? "";

  const title = target.kind === "plan" ? `Add to ${slotName.toLowerCase()}` : target.kind === "entry" ? `Add to ${target.title}` : target.kind === "recipe" ? `Add to ${target.title}` : target.title;
  const subtitle = target.kind === "plan" ? relativeDay(date, today) : target.kind === "entry" ? "Only this planned copy changes" : target.kind === "recipe" ? "Recipe template" : "Pick a food";

  /** Opens the food editor; the corrected values are kept as the user's own and the food shows up in My foods. */
  const fixValues = (foodId: string) => { onLeave(); navigate(`/foods/${foodId}/edit`); };

  /** Commits one or more picked portions to the target. Returns true when it worked. */
  const commit = (parts: { food?: PortionDraft; recipe?: { recipeId: string; portions: PortionDraft[] } }[], eaten: boolean): boolean => {
    const errors: string[] = [];
    let added = 0;
    for (const p of parts) {
      let err: string | null = null;
      if (target.kind === "plan") {
        const c = p.recipe
          ? store.mutate("addRecipe", { date, slotId, recipeId: p.recipe.recipeId, portions: p.recipe.portions, eaten })
          : store.mutate("addSingle", { date, slotId, ...p.food, eaten });
        err = c.error;
      } else if (target.kind === "entry" && p.food) {
        err = store.mutate("addIngredient", { entryId: target.entryId, ...p.food }).error;
      } else if (target.kind === "recipe" && p.food) {
        const r = engine.query<{ recipe: Recipe } | null>("recipe", { id: target.recipeId });
        const current = (r?.recipe.ingredients ?? []).map((i) => ({ foodId: i.foodId, unitId: i.unitId, amount: i.amount }));
        err = store.mutate("setRecipeIngredients", { id: target.recipeId, portions: [...current, p.food] }).error;
      } else if (target.kind === "pick" && p.food) {
        target.onPick(p.food);
      }
      if (err) errors.push(err); else added++;
    }
    if (errors.length) { toast.error(errors[0]); return false; }
    if (target.kind === "plan") toast(`${added === 1 ? "Added" : `${added} items added`} to ${slotName.toLowerCase()}${eaten ? " · eaten" : ""}`);
    return true;
  };

  return (
    <>
      <div className={cn("flex items-center gap-2 px-4 pb-2 pt-3", headerClass)}>
        {step.kind !== "list" && (
          <button onClick={() => setStep({ kind: "list" })} aria-label="Back to search" className="grid size-9 shrink-0 place-items-center rounded-full hover:bg-line-2">
            <ArrowLeft className="size-5" />
          </button>
        )}
        <div className="min-w-0 flex-1">
          <Title className="truncate">{title}</Title>
          <Description className="truncate">{subtitle}</Description>
        </div>
        {target.kind === "plan" && (
          <Select value={slotId} onValueChange={setSlotId}>
            <SelectTrigger size="sm" aria-label="Meal" className="w-[130px]"><SelectValue /></SelectTrigger>
            <SelectContent>{slots.map((s) => <SelectItem key={s.id} value={s.id}>{s.name}</SelectItem>)}</SelectContent>
          </Select>
        )}
      </div>
      <div className="flex min-h-0 flex-1 flex-col">
        {step.kind === "list" && (
          <FoodSearch recipesAllowed={recipesAllowed} onFood={(id) => setStep({ kind: "food", foodId: id })}
            onRecipe={(id) => setStep({ kind: "recipe", recipeId: id })} onVoice={() => setStep({ kind: "voice" })} onClose={onLeave}
            onQuickAdd={setQuick} date={date} onCopyEntry={setCopyFrom} />
        )}
        {copyFrom && target.kind === "plan" && (
          <CopyPreviewDialog key={copyFrom.id} entry={copyFrom} toDate={date} toSlot={slotId} onClose={() => setCopyFrom(null)} onDone={onDone} />
        )}
        {quick && (
          <QuickAddDialog key={quick.id} item={quick} target={target} date={date} onClose={() => setQuick(null)}
            onFix={() => { setQuick(null); fixValues(quick.id); }}
            onAdd={(p, eaten) => { if (commit([{ food: p }], eaten)) { setQuick(null); onDone(); } }} />
        )}
        {step.kind === "food" && (
          <FoodPortion key={step.foodId} foodId={step.foodId} target={target} date={date} onFix={() => fixValues(step.foodId)}
            onAdd={(p, eaten) => commit([{ food: p }], eaten) && onDone()} />
        )}
        {step.kind === "recipe" && (
          <RecipePortion key={step.recipeId} recipeId={step.recipeId} date={date} showEaten={target.kind === "plan"}
            onAdd={(portions, eaten) => commit([{ recipe: { recipeId: step.recipeId, portions } }], eaten) && onDone()} />
        )}
        {step.kind === "voice" && (
          <VoiceEntry target={target} date={date} onAdd={(parts, eaten) => commit(parts.map((food) => ({ food })), eaten) && onDone()} />
        )}
      </div>
    </>
  );
}

/* ---------- search ---------- */

function FoodSearch({ recipesAllowed, onFood, onRecipe, onVoice, onClose, onQuickAdd, date, onCopyEntry }: {
  recipesAllowed: boolean; onFood: (id: string) => void; onRecipe: (id: string) => void; onVoice: () => void; onClose: () => void;
  onQuickAdd: (it: ListItem) => void; date: string; onCopyEntry: (e: Entry) => void;
}) {
  const [q, setQ] = React.useState("");
  const [tab, setTab] = React.useState<string>("recent");
  const items = useQuery<ListItem[]>("foods", { tab, q, recipes: recipesAllowed, limit: 80 });
  const country = useQuery<SettingsView>("settings").settings.offCountry || "de";
  const [off, setOff] = React.useState<{ q: string; items: OffItem[]; hidden: OffItem[]; raw: Record<string, unknown>[] } | null>(null);
  const [showHidden, setShowHidden] = React.useState(false);
  const [offBusy, setOffBusy] = React.useState(false);
  const [offError, setOffError] = React.useState<string | null>(null);
  const isBarcode = /^\d{8,14}$/.test(q.trim());
  // Recipes and "Other days" only when adding to a meal of the plan.
  const tabs = TABS.filter((t) => recipesAllowed || (t.id !== "recipes" && t.id !== "days"));
  const otherDays = tab === "days" && !q;

  React.useEffect(() => { setOff(null); setOffError(null); setShowHidden(false); }, [q]);

  const searchOff = async () => {
    setOffBusy(true); setOffError(null);
    try {
      if (isBarcode) {
        const r = await offProduct(q.trim(), country);
        if (!r) setOffError("No product with this barcode on Open Food Facts. You can create it yourself.");
        else setOff({ q, items: [r.item], hidden: [], raw: [r.raw] });
      } else {
        const r = await offSearch(q.trim(), country);
        setOff({ q, ...r });
        if (!r.items.length && !r.hidden.length) setOffError("Nothing found on Open Food Facts.");
      }
    } catch (e) {
      setOffError(e instanceof Error ? `${e.message}. Check the connection.` : "Open Food Facts didn't answer.");
    } finally { setOffBusy(false); }
  };

  const pickOff = (it: OffItem) => {
    if (it.cachedId) { onFood(it.cachedId); return; }
    const raw = off?.raw.find((r) => String(r.code) === it.barcode);
    if (!raw) return;
    const c = store.mutate("storeOff", { product: raw });
    if (c.error || !c.id) toast.error(c.error ?? "Couldn't save this product");
    else onFood(c.id);
  };

  return (
    <>
      <div className="flex flex-col gap-2.5 px-4 pb-3">
        <div className="flex items-center gap-2">
          <div className="relative flex-1">
            <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-subtle" />
            <Input autoFocus value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search foods, recipes or a barcode"
              aria-label="Search" className="pl-9" onKeyDown={(e) => { if (e.key === "Enter" && q.trim() && !items.length) void searchOff(); }} />
          </div>
          <Button variant="soft" size="icon" onClick={onVoice} aria-label="Say what you ate (German)"><Mic /></Button>
        </div>
        {!q && (
          <div className="flex gap-1.5 overflow-x-auto scrollbar-none">
            {tabs.map((t) => (
              <button key={t.id} onClick={() => setTab(t.id)} aria-pressed={tab === t.id}
                className={cn("h-8 shrink-0 rounded-full px-3 text-[12px] font-bold", tab === t.id ? "bg-ink text-white" : "bg-bg text-ink hover:bg-line-2")}>
                {t.label}
              </button>
            ))}
          </div>
        )}
      </div>
      <div className="min-h-0 flex-1 overflow-y-auto px-2 pb-3">
        {otherDays && <OtherDays targetDate={date} onPick={onCopyEntry} />}
        {!otherDays && items.map((it) => <ItemRow key={`${it.kind}-${it.id}`} it={it} onClick={() => (it.kind === "recipe" ? onRecipe(it.id) : onFood(it.id))}
          onQuickAdd={() => onQuickAdd(it)} />)}
        {!otherDays && !items.length && !q && (
          <p className="px-3 py-8 text-center text-[13px] font-semibold text-muted">
            {tab === "favorites" ? "No favourites yet. Tap the heart on a food to keep it here." : tab === "recent" ? "Nothing added yet. Search for a food, or look it up on Open Food Facts." : "Nothing here yet."}
          </p>
        )}
        {q.trim().length >= 2 && (
          <div className="mt-2 flex flex-col gap-1 border-t border-line-2 px-2 pt-3">
            {!off && (
              <Button variant="outline" onClick={searchOff} disabled={offBusy} className="self-start">
                {offBusy ? <Loader2 className="animate-spin" /> : isBarcode ? <Barcode /> : <Globe />}
                {isBarcode ? `Look up barcode ${q.trim()}` : `Search Open Food Facts for “${q.trim()}”`}
              </Button>
            )}
            {offError && <p className="px-1 text-[12px] font-semibold text-warn">{offError}</p>}
            {off && (off.items.length > 0 || off.hidden.length > 0) && (
              <div className="flex items-baseline justify-between gap-2 px-1 pt-1">
                <span className="text-[11px] font-extrabold uppercase tracking-wide text-subtle">Open Food Facts</span>
                {!isBarcode && <span className="text-[10px] font-semibold text-subtle">Complete, plausible and local products first</span>}
              </div>
            )}
            {off?.items.map((it) => <OffRow key={it.barcode} it={it} onClick={() => pickOff(it)} />)}
            {off && off.hidden.length > 0 && (
              showHidden ? (
                <>
                  <div className="px-1 pt-2 text-[11px] font-extrabold uppercase tracking-wide text-subtle">Missing calories or macros</div>
                  {off.hidden.map((it) => <OffRow key={it.barcode} it={it} onClick={() => pickOff(it)} />)}
                </>
              ) : (
                <Button variant="ghost" size="sm" className="self-start text-muted" onClick={() => setShowHidden(true)}>
                  <ChevronDown /> {off.hidden.length} {off.hidden.length === 1 ? "entry" : "entries"} without full values hidden
                </Button>
              )
            )}
          </div>
        )}
      </div>
      <div className="flex flex-wrap gap-2 border-t border-line-2 px-4 py-3">
        <Button variant="ghost" size="sm" onClick={() => { onClose(); navigate(`/foods/new${q ? `?name=${encodeURIComponent(q)}` : ""}`); }}><Plus /> Create product</Button>
        {recipesAllowed && <Button variant="ghost" size="sm" className="text-recipe" onClick={() => { onClose(); navigate("/recipes/new"); }}><Plus /> Create recipe</Button>}
      </div>
    </>
  );
}

/** "Other days": the entries of one day (yesterday of the target day first); tapping one opens the copy preview. */
function OtherDays({ targetDate, onPick }: { targetDate: string; onPick: (e: Entry) => void }) {
  const [day, setDay] = React.useState(() => addDays(targetDate, -1));
  const today = useStore((s) => s.today);
  const d = useQuery<Day>("day", { date: day });
  const sections = d.sections.filter((s) => s.entries.length);
  return (
    <div className="flex flex-col">
      <div className="flex items-center gap-1 px-1 pb-1">
        <Button variant="ghost" size="icon" aria-label="Previous day" onClick={() => setDay(addDays(day, -1))}><ChevronLeft /></Button>
        <span className="flex-1 text-center text-[14px] font-extrabold">{relativeDay(day, today)}</span>
        <Button variant="ghost" size="icon" aria-label="Next day" onClick={() => setDay(addDays(day, 1))}><ChevronRight /></Button>
      </div>
      {!sections.length && <p className="px-3 py-8 text-center text-[13px] font-semibold text-muted">Nothing planned on that day.</p>}
      {sections.map((s) => (
        <div key={s.slot.id} className="flex flex-col">
          <div className="px-3 pt-2 text-[11px] font-extrabold uppercase tracking-wide text-subtle">{s.slot.name}</div>
          {s.entries.map((e) => (
            <button key={e.id} onClick={() => onPick(e)} aria-label={`Copy ${e.title} here`}
              className="flex w-full items-center gap-3 rounded-[14px] px-2.5 py-2.5 text-left hover:bg-bg">
              <span className={cn("grid size-9 shrink-0 place-items-center rounded-[11px] text-[13px] font-extrabold", e.kind === "RECIPE" ? "bg-recipe-bg text-recipe" : "bg-accent-bg text-accent-text")}>
                {e.kind === "RECIPE" ? "R" : <Plus className="size-5" strokeWidth={2.75} />}
              </span>
              <span className="min-w-0 flex-1">
                <span className="block truncate text-[14px] font-bold">{e.title}</span>
                <span className="block truncate text-[11px] font-semibold text-muted">{e.amountText}{e.eaten ? " · eaten" : ""}</span>
              </span>
              <span className="flex shrink-0 flex-col items-end">
                <span className="text-[13px] font-extrabold tnum">{fmt(e.numbers.kcal)} kcal</span>
                <MacroText n={e.numbers} className="text-[10px]" />
              </span>
            </button>
          ))}
        </div>
      ))}
    </div>
  );
}

/**
 * One row of the list. Foods get a plus button that opens the quick amount dialog; the rest of the row opens the
 * full portion step. Recipes keep their "R" tile, because their amounts are set per ingredient.
 */
function ItemRow({ it, onClick, onQuickAdd }: { it: ListItem; onClick: () => void; onQuickAdd: () => void }) {
  return (
    <div className="flex w-full items-center gap-1 rounded-[14px] pl-1 hover:bg-bg">
      {it.kind === "recipe" ? (
        <span className="m-1.5 grid size-9 shrink-0 place-items-center rounded-[11px] bg-recipe-bg text-[13px] font-extrabold text-recipe">R</span>
      ) : (
        <button onClick={onQuickAdd} aria-label={`Quick add ${it.name}`}
          className="m-1.5 grid size-9 shrink-0 place-items-center rounded-full bg-accent-bg text-accent-text transition hover:bg-accent hover:text-white active:scale-95">
          <Plus className="size-5" strokeWidth={2.75} />
        </button>
      )}
    <button onClick={onClick} className="flex min-w-0 flex-1 items-center gap-3 py-2.5 pr-2.5 text-left">
      <span className="min-w-0 flex-1">
        <span className="flex items-center gap-1.5">
          <span className="truncate text-[14px] font-bold">{it.name}</span>
          {it.favourite && <Heart className="size-3 shrink-0 fill-danger text-danger" />}
          {it.kind === "recipe" && <Badge variant="recipe">RECIPE</Badge>}
          {it.trusted && <VerifiedBadge byYou={it.verified} />}
        </span>
        <span className="flex items-baseline gap-2 truncate text-[11px] font-semibold text-muted">
          {it.brand && <span className="truncate">{it.brand}</span>}
          <span className="shrink-0">{it.kind === "recipe" ? `${it.ingredientCount} ingredients` : it.amountLabel}</span>
        </span>
      </span>
      <span className="flex shrink-0 flex-col items-end">
        <span className="text-[13px] font-extrabold tnum">{it.hasEnergy ? `${fmt(it.numbers.kcal)} kcal` : <Badge variant="warning">kcal missing</Badge>}</span>
        <MacroText n={it.numbers} className="text-[10px]" />
      </span>
    </button>
    </div>
  );
}

/** Built-in basic food with USDA values (decision #62), or a food the user checked and verified (decision #63). */
export function VerifiedBadge({ byYou = false }: { byYou?: boolean }) {
  return (
    <Badge variant="ok" title={byYou ? "Verified by you: you checked these values" : "Built-in food with USDA FoodData Central values"}>
      <ShieldCheck className="size-3" />VERIFIED
    </Badge>
  );
}

/** "Mark as verified" (decision #63): the user checked the values against the label or another source. */
export function VerifiedSwitch({ checked, onChange }: { checked: boolean; onChange: (v: boolean) => void }) {
  return (
    <label className="flex items-center justify-between gap-3">
      <span className="min-w-0">
        <span className="flex items-center gap-1.5 text-[13px] font-bold"><ShieldCheck className="size-4 text-accent-text" />Mark as verified</span>
        <span className="block text-[11px] font-semibold text-muted">
          {checked ? "You checked these values. Shown as verified and ranked with the built-in foods." : "Turn on once you've checked the values against the label."}
        </span>
      </span>
      <Switch checked={checked} onCheckedChange={onChange} aria-label="Mark as verified" />
    </label>
  );
}

function OffRow({ it, onClick }: { it: OffItem; onClick: () => void }) {
  const sub = [it.brand, it.servingLabel, it.yours ? null : it.cachedId ? "already in your foods" : null, it.merged > 0 ? `${it.merged + 1} entries merged` : null];
  return (
    <button onClick={onClick} className="flex w-full items-center gap-3 rounded-[14px] px-1.5 py-2.5 text-left hover:bg-bg">
      <span className="grid size-9 shrink-0 place-items-center rounded-[11px] bg-bg text-muted"><Globe className="size-4" /></span>
      <span className="min-w-0 flex-1">
        <span className="flex items-center gap-1.5">
          <span className="truncate text-[14px] font-bold">{it.name}</span>
          {it.yours && <Badge variant="ok">YOUR VALUES</Badge>}
          {it.issues.length > 0 && <Badge variant="warning" title={it.issues.join(" · ")}>CHECK VALUES</Badge>}
        </span>
        <span className="block truncate text-[11px] font-semibold text-muted">{sub.filter(Boolean).join(" · ")}</span>
      </span>
      <span className="flex shrink-0 flex-col items-end">
        {it.hasNutrition ? <span className="text-[13px] font-extrabold tnum">{fmt(it.per100.kcal)} kcal</span> : <Badge variant="warning">kcal missing</Badge>}
        {it.complete ? <MacroText n={it.per100} className="text-[10px]" /> : <span className="text-[10px] font-bold text-subtle">per 100 g</span>}
      </span>
    </button>
  );
}

/* ---------- portion ---------- */

export function EatenSwitch({ eaten, setEaten }: { eaten: boolean; setEaten: (v: boolean) => void }) {
  return (
    <label className="flex items-center justify-between gap-3 rounded-[14px] bg-bg px-3 py-2.5">
      <span>
        <span className="block text-[13px] font-bold">Already eaten</span>
        <span className="block text-[11px] font-semibold text-muted">Off: planned only</span>
      </span>
      <Switch checked={eaten} onCheckedChange={setEaten} />
    </label>
  );
}

function FoodPortion({ foodId, target, date, onAdd, onFix }: {
  foodId: string; target: AddTarget; date: string; onAdd: (p: PortionDraft, eaten: boolean) => void; onFix: () => void;
}) {
  const detail = useQuery<FoodDetail | null>("food", { id: foodId });
  const today = useStore((s) => s.today);
  const [unitId, setUnitId] = React.useState(detail?.food.defaultUnitId ?? "");
  const [amount, setAmount] = React.useState(detail?.food.defaultAmount ?? 1);
  const [eaten, setEaten] = React.useState(date < today);
  if (!detail) return <p className="p-6 text-center text-muted">This food no longer exists.</p>;
  const f = detail.food;
  const portion: PortionDraft = { foodId, unitId, amount };
  const numbers = engine.query<Numbers>("portion", { portions: [portion] });
  return (
    <>
      <div className="flex min-h-0 flex-1 flex-col gap-4 overflow-y-auto px-4 pb-4">
        <div className="flex items-start gap-3 pt-1">
          <div className="min-w-0 flex-1">
            <div className="text-[18px] font-extrabold leading-tight">{f.name}</div>
            <div className="flex items-center gap-1.5 text-[12px] font-semibold text-muted">
              {f.trusted && <VerifiedBadge byYou={f.verified} />}
              <span className="truncate">{[f.brand, f.source === "BUILT_IN" ? "USDA values" : f.sourceLabel].filter(Boolean).join(" · ")}</span>
            </div>
          </div>
          <button onClick={() => store.mutate("setFavourite", { foodId, favourite: !f.favourite })} aria-label={f.favourite ? "Remove from favourites" : "Add to favourites"}
            className="grid size-10 place-items-center rounded-full hover:bg-line-2">
            <Heart className={cn("size-5", f.favourite ? "fill-danger text-danger" : "text-faint")} />
          </button>
        </div>
        {!f.hasEnergy && <p className="rounded-[12px] bg-warn-bg px-3 py-2 text-[12px] font-semibold text-warn">Open Food Facts has no calories for this product. Add them under My foods so the day counts correctly.</p>}
        <ValueIssues issues={f.issues} kcal={f.hasEnergy ? f.per100.kcal : null} macroKcal={f.macroKcal} onFix={onFix} />
        <AmountStepper foodId={foodId} unitId={unitId} amount={amount} units={f.units} name={f.name} commitDelay={250}
          onChange={(u, a) => { setUnitId(u); setAmount(a); }} />
        <PortionNumbers numbers={numbers} />
        {target.kind === "plan" && <Effect date={date} portions={[portion]} />}
        {target.kind === "plan" && <EatenSwitch eaten={eaten} setEaten={setEaten} />}
      </div>
      <div className="border-t border-line-2 px-4 py-3">
        <Button size="lg" className="w-full" onClick={() => onAdd(portion, eaten)}><Check /> {target.kind === "pick" ? "Use this" : "Add"} · {fmt(numbers.kcal)} kcal</Button>
      </div>
    </>
  );
}

function PortionNumbers({ numbers }: { numbers: Numbers }) {
  return (
    <div className="grid grid-cols-5 gap-2 rounded-[16px] bg-bg p-3 text-center">
      <div><div className="text-[17px] font-extrabold tnum">{fmt(numbers.kcal)}</div><div className="text-[10px] font-bold text-muted">kcal</div></div>
      {MACROS.map((m) => (
        <div key={m.key}>
          <div className="text-[17px] font-extrabold tnum" style={{ color: m.color }}>{numbers[m.key === "protein" ? "p" : m.key === "fat" ? "f" : m.key === "carbs" ? "c" : "fib"]}</div>
          <div className="text-[10px] font-bold text-muted">{m.name}</div>
        </div>
      ))}
    </div>
  );
}

/**
 * Quick add from the list's plus button: type the amount and see straight away how the day's calories and macros
 * change. Nothing is logged until "Add" is pressed (the confirm step).
 */
function QuickAddDialog({ item, target, date, onAdd, onClose, onFix }: {
  item: ListItem; target: AddTarget; date: string; onAdd: (p: PortionDraft, eaten: boolean) => void; onClose: () => void; onFix: () => void;
}) {
  const detail = useQuery<FoodDetail | null>("food", { id: item.id });
  const today = useStore((s) => s.today);
  // Start from the amount the row shows (the last-added amount on Recent), else the food's default serving.
  const [unitId, setUnitId] = React.useState(item.unitId ?? detail?.food.defaultUnitId ?? "");
  const [amount, setAmount] = React.useState(item.amount ?? detail?.food.defaultAmount ?? 1);
  const [eaten, setEaten] = React.useState(date < today);
  const content = React.useRef<HTMLDivElement>(null);
  const f = detail?.food;
  const portion: PortionDraft = { foodId: item.id, unitId, amount };
  const numbers = f ? engine.query<Numbers>("portion", { portions: [portion] }) : null;
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent ref={content} className="gap-3.5 md:max-w-lg"
        onOpenAutoFocus={(e) => {
          // Land in the amount field with the number selected, so typing replaces it.
          const input = content.current?.querySelector<HTMLInputElement>("input[inputmode=decimal]");
          if (input) { e.preventDefault(); input.focus(); }
        }}>
        <DialogHeader>
          <DialogTitle className="truncate">{item.name}</DialogTitle>
          <DialogDescription className="truncate">{f ? [f.brand, f.sourceLabel].filter(Boolean).join(" · ") || "How much?" : "This food no longer exists."}</DialogDescription>
        </DialogHeader>
        {f && numbers && (
          <>
            {!f.hasEnergy && <p className="rounded-[12px] bg-warn-bg px-3 py-2 text-[12px] font-semibold text-warn">Open Food Facts has no calories for this product. Add them under My foods so the day counts correctly.</p>}
            <ValueIssues issues={f.issues} kcal={f.hasEnergy ? f.per100.kcal : null} macroKcal={f.macroKcal} onFix={onFix} />
            <AmountStepper foodId={item.id} unitId={unitId} amount={amount} units={f.units} name={f.name} commitDelay={150}
              onChange={(u, a) => { setUnitId(u); setAmount(a); }} />
            {target.kind === "plan" ? <Effect date={date} portions={[portion]} /> : <PortionNumbers numbers={numbers} />}
            {target.kind === "plan" && <EatenSwitch eaten={eaten} setEaten={setEaten} />}
            <div className="flex gap-2 pt-1">
              <Button variant="ghost" size="lg" onClick={onClose}>Cancel</Button>
              <Button size="lg" className="flex-1" disabled={amount <= 0} onClick={() => onAdd(portion, eaten)}>
                <Check /> {target.kind === "pick" ? "Use this" : "Add"} · {fmt(numbers.kcal)} kcal
              </Button>
            </div>
          </>
        )}
      </DialogContent>
    </Dialog>
  );
}

function RecipePortion({ recipeId, date, showEaten, onAdd }: { recipeId: string; date: string; showEaten: boolean; onAdd: (p: PortionDraft[], eaten: boolean) => void }) {
  const r = useQuery<{ recipe: Recipe } | null>("recipe", { id: recipeId });
  const today = useStore((s) => s.today);
  const [portions, setPortions] = React.useState<PortionDraft[]>(() => (r?.recipe.ingredients ?? []).map((i) => ({ foodId: i.foodId, unitId: i.unitId, amount: i.amount })));
  const [eaten, setEaten] = React.useState(date < today);
  if (!r) return <p className="p-6 text-center text-muted">This recipe no longer exists.</p>;
  const numbers = engine.query<Numbers>("portion", { portions });
  return (
    <>
      <div className="flex min-h-0 flex-1 flex-col gap-3 overflow-y-auto px-4 pb-4">
        <div className="pt-1">
          <div className="flex items-center gap-2"><span className="text-[18px] font-extrabold">{r.recipe.name}</span><Badge variant="recipe">RECIPE</Badge></div>
          <p className="text-[12px] font-semibold text-recipe">Planning makes your own copy. Changes here don't touch the template.</p>
        </div>
        <div className="flex flex-col rounded-[16px] bg-bg px-3 py-1">
          {r.recipe.ingredients.map((ing, i) => portions[i] && (
            <div key={ing.id} className="flex flex-col gap-1.5 border-b border-line-2 py-2.5 last:border-b-0">
              <div className="flex items-center justify-between gap-2">
                <span className="truncate text-[13px] font-bold">{ing.name}</span>
                <button aria-label={`Leave out ${ing.name}`} onClick={() => setPortions(portions.map((p, j) => (j === i ? { ...p, amount: 0 } : p)))}
                  className={cn("text-[11px] font-bold", portions[i].amount === 0 ? "text-accent-text" : "text-faint hover:text-danger")}>
                  {portions[i].amount === 0 ? "left out" : "leave out"}
                </button>
              </div>
              {portions[i].amount > 0 && (
                <AmountStepper foodId={ing.foodId} unitId={portions[i].unitId} amount={portions[i].amount} units={ing.units} name={ing.name} commitDelay={250}
                  onChange={(u, a) => setPortions(portions.map((p, j) => (j === i ? { ...p, unitId: u, amount: a } : p)))} />
              )}
            </div>
          ))}
        </div>
        <div className="flex items-baseline justify-between px-1">
          <span className="text-[13px] font-extrabold">{fmt(numbers.kcal)} kcal</span>
          <MacroText n={numbers} />
        </div>
        {showEaten && <Effect date={date} portions={portions.filter((p) => p.amount > 0)} />}
        {showEaten && <EatenSwitch eaten={eaten} setEaten={setEaten} />}
      </div>
      <div className="border-t border-line-2 px-4 py-3">
        <Button size="lg" variant="recipe" className="w-full" disabled={!portions.some((p) => p.amount > 0)} onClick={() => onAdd(portions.filter((p) => p.amount > 0), eaten)}>
          <Check /> Add recipe · {fmt(numbers.kcal)} kcal
        </Button>
      </div>
    </>
  );
}

/** "Effect on the day": calories and macros before → after, with the status the day would get. */
export function Effect({ date, portions }: { date: string; portions: PortionDraft[] }) {
  const today = useStore((s) => s.today);
  const version = useStore((s) => s.version);
  const e = React.useMemo(() => engine.query<{ before: Summary; after: Summary; added: Numbers }>("effect", { date, portions }), [date, JSON.stringify(portions), version]);
  const rows = [
    (() => {
      const z = e.after.calories.zone, after = e.after.calories.planned;
      return { name: "Calories", color: "var(--color-ink)", band: "var(--color-check)", before: e.before.calories.planned, after, status: e.after.calories.status, unit: "kcal",
        goal: z ? `${fmt(z.low)}–${fmt(z.high)}` : null, lo: z?.low ?? null, hi: z?.high ?? null, max: Math.max((z?.high ?? after) * 1.3, after * 1.05, 1) };
    })(),
    ...MACROS.map((m) => {
      const k = m.key as "protein" | "fat" | "carbs" | "fiber";
      const r = e.after[k].range, after = e.after[k].planned;
      // Bar scale as on the phone (Charts.kt scaleMax), widened so a value past the goal still fits.
      const base = r == null ? after * 1.3 : r.max == null ? r.min * 1.6 : r.max * 1.3;
      return { name: m.name, color: m.color, band: m.soft, before: e.before[k].planned, after, status: e.after[k].status, unit: "g",
        goal: r?.text ?? null, lo: r?.min ?? null, hi: r?.max ?? null, max: Math.max(base, after * 1.05, 1) };
    }),
  ];
  return (
    <div className="rounded-[16px] border border-line p-3">
      <div className="mb-2 flex items-center gap-1.5 text-[12px] font-extrabold">
        <Sparkles className="size-3.5 text-accent" /> <span className="flex-1">Effect on {relativeDay(date, today).toLowerCase()}'s plan</span>
        <Legend items={[{ color: "var(--color-check)", label: "planned" }, { color: "var(--color-ink)", label: "this food" }]} />
      </div>
      <div className="flex flex-col gap-2">
        {rows.map((r) => (
          <div key={r.name} className="grid grid-cols-[72px_minmax(0,1fr)_auto] items-center gap-2 text-[12px]">
            <span className="font-extrabold" style={{ color: r.color }}>{r.name}</span>
            <span className="truncate font-semibold text-muted tnum">
              {fmt(r.before)} → <span className="font-extrabold text-ink">{fmt(r.after)}</span> {r.unit}
              {r.goal && <span className="text-subtle"> · goal {r.goal}</span>}
              {r.after !== r.before && <span className="text-subtle"> ({signed(r.after - r.before)})</span>}
            </span>
            <StatusChip status={r.status} />
            <EffectBar className="col-start-2 col-end-4" {...r} />
          </div>
        ))}
      </div>
    </div>
  );
}

/** One row's bar in "Effect on the day" (phone: AddFoodScreen.kt EffectBar): already planned soft, this food solid on top, goal zone hatched. */
function EffectBar({ before, after, lo, hi, max, color, band, className }: { before: number; after: number; lo: number | null; hi: number | null; max: number; color: string; band: string; className?: string }) {
  const pct = (v: number) => Math.max(0, Math.min(100, (v / max) * 100));
  const b = pct(before), a = pct(after);
  return (
    <div aria-hidden className={cn("relative h-2 overflow-hidden rounded-full bg-track", className)}>
      <div className="absolute inset-y-0 left-0" style={{ width: `${Math.min(a, b)}%`, background: band }} />
      {a > b && <div className="absolute inset-y-0" style={{ left: `${b}%`, width: `${a - b}%`, background: color }} />}
      {lo != null && <div className="hatch absolute inset-y-0" style={{ left: `${pct(lo)}%`, width: `${(hi != null ? pct(hi) : 100) - pct(lo)}%` }} />}
    </div>
  );
}

/* ---------- voice ---------- */

interface Picked { item: VoiceItem; foodId: string | null; unitId: string; amount: number; note: string | null; off?: OffItem[]; offBusy?: boolean }

function VoiceEntry({ target, date, onAdd }: { target: AddTarget; date: string; onAdd: (p: PortionDraft[], eaten: boolean) => void }) {
  const today = useStore((s) => s.today);
  const [text, setText] = React.useState("");
  const [picked, setPicked] = React.useState<Picked[] | null>(null);
  const [eaten, setEaten] = React.useState(date <= today && target.kind === "plan");
  const country = useQuery<SettingsView>("settings").settings.offCountry || "de";
  const offRaw = React.useRef(new Map<string, Record<string, unknown>>());

  const parse = (t: string) => {
    const items = engine.query<VoiceItem[]>("voice", { text: t });
    setPicked(items.map((item) => ({ item, foodId: item.foodId, unitId: item.unitId ?? "", amount: item.resolvedAmount ?? 1, note: item.note })));
  };
  const v = useVoice((t) => { setText(t); parse(t); });
  React.useEffect(() => { if (v.supported) v.start(); }, []); // eslint-disable-line react-hooks/exhaustive-deps

  const choose = (i: number, foodId: string) => {
    if (!picked) return;
    const it = picked[i].item;
    const r = engine.query<{ unitId: string; amount: number; note: string | null } | null>("voiceResolve", { foodId, query: it.query, amount: it.amount, unit: it.unit });
    setPicked(picked.map((p, j) => (j === i ? { ...p, foodId, unitId: r?.unitId ?? "", amount: r?.amount ?? 1, note: r?.note ?? null, off: undefined } : p)));
  };
  const searchOff = async (i: number) => {
    if (!picked) return;
    setPicked((ps) => ps && ps.map((p, j) => (j === i ? { ...p, offBusy: true } : p)));
    try {
      const r = await offSearch(picked[i].item.query, country);
      r.raw.forEach((raw) => offRaw.current.set(String(raw.code), raw));
      setPicked((ps) => ps && ps.map((p, j) => (j === i ? { ...p, off: r.items.slice(0, 6), offBusy: false } : p)));
      if (!r.items.length) toast("Nothing found on Open Food Facts");
    } catch (e) {
      toast.error(e instanceof Error ? e.message : "Open Food Facts didn't answer");
      setPicked((ps) => ps && ps.map((p, j) => (j === i ? { ...p, offBusy: false } : p)));
    }
  };
  const pickOff = (i: number, it: OffItem) => {
    let id = it.cachedId;
    if (!id) {
      const raw = offRaw.current.get(it.barcode);
      const c = raw ? store.mutate("storeOff", { product: raw }) : null;
      if (!c || c.error || !c.id) { toast.error(c?.error ?? "Couldn't save this product"); return; }
      id = c.id;
    }
    choose(i, id);
  };

  const ready = picked?.filter((p) => p.foodId) ?? [];
  return (
    <>
      <div className="flex min-h-0 flex-1 flex-col gap-3 overflow-y-auto px-4 pb-4">
        <div className="flex flex-col items-center gap-3 rounded-[18px] bg-bg px-4 py-5 text-center">
          <button onClick={v.listening ? v.stop : v.start} disabled={!v.supported} aria-label={v.listening ? "Stop listening" : "Start listening"}
            className={cn("grid size-16 place-items-center rounded-full text-white shadow-lift transition-colors disabled:opacity-40", v.listening ? "animate-pulse bg-danger" : "bg-accent")}>
            {v.supported ? <Mic className="size-7" /> : <MicOff className="size-7" />}
          </button>
          <div className="text-[13px] font-bold">{v.listening ? "Listening… say it in German" : v.supported ? "Tap and say what you ate" : "This browser can't listen. Type the sentence instead."}</div>
          <div className="text-[12px] font-semibold text-muted">e.g. „200 Gramm Skyr und eine Banane“</div>
          {v.interim && v.listening && <div className="text-[14px] font-bold">„{v.interim}“</div>}
          {v.error && <div className="text-[12px] font-semibold text-warn">{v.error}</div>}
        </div>
        <div className="flex gap-2">
          <Textarea value={text} onChange={(e) => setText(e.target.value)} placeholder="Or type: 2 Eier, 1 EL Olivenöl" rows={2} aria-label="What you ate" className="min-h-0" />
          <Button variant="outline" onClick={() => parse(text)} disabled={!text.trim()} className="self-stretch">Check</Button>
        </div>
        {picked && picked.length === 0 && <p className="text-center text-[13px] font-semibold text-muted">Couldn't find a food in that sentence.</p>}
        {picked?.map((p, i) => {
          const food = p.foodId ? engine.query<FoodDetail | null>("food", { id: p.foodId })?.food ?? null : null;
          const candidates: Food[] = p.item.candidates;
          return (
            <div key={i} className="flex flex-col gap-2 rounded-[16px] border border-line p-3">
              <div className="flex items-center justify-between gap-2">
                <span className="text-[12px] font-semibold text-muted">You said: <span className="font-bold text-ink">„{[p.item.amount, p.item.unit?.toLowerCase(), p.item.query].filter((x) => x != null).join(" ")}“</span></span>
                <button aria-label="Remove" onClick={() => setPicked(picked.filter((_, j) => j !== i))} className="grid size-7 place-items-center rounded-full text-faint hover:bg-line-2 hover:text-danger"><Trash2 className="size-3.5" /></button>
              </div>
              {candidates.length > 0 && (
                <Select value={p.foodId ?? ""} onValueChange={(id) => choose(i, id)}>
                  <SelectTrigger aria-label="Food"><SelectValue placeholder="Pick a food" /></SelectTrigger>
                  <SelectContent>
                    {candidates.map((c) => <SelectItem key={c.id} value={c.id}>{c.displayName}</SelectItem>)}
                    {food && !candidates.some((c) => c.id === food.id) && <SelectItem value={food.id}>{food.displayName}</SelectItem>}
                  </SelectContent>
                </Select>
              )}
              {!candidates.length && food && <div className="text-[14px] font-bold">{food.displayName}</div>}
              {!candidates.length && !food && <div className="text-[12px] font-semibold text-warn">Not in your foods yet.</div>}
              {food && <AmountStepper foodId={food.id} unitId={p.unitId} amount={p.amount} units={food.units} name={food.name} commitDelay={250}
                onChange={(u, a) => setPicked(picked.map((x, j) => (j === i ? { ...x, unitId: u, amount: a, note: null } : x)))} />}
              {p.note && <div className="text-[11px] font-semibold text-warn">{p.note}</div>}
              {!p.off && (
                <Button variant="link" size="sm" className="self-start px-0" onClick={() => searchOff(i)} disabled={p.offBusy}>
                  {p.offBusy ? <Loader2 className="animate-spin" /> : <Globe />} {food ? "Wrong food? Search Open Food Facts" : "Search Open Food Facts"}
                </Button>
              )}
              {p.off?.map((it) => <OffRow key={it.barcode} it={it} onClick={() => pickOff(i, it)} />)}
            </div>
          );
        })}
        {picked && picked.length > 0 && target.kind === "plan" && <EatenSwitch eaten={eaten} setEaten={setEaten} />}
      </div>
      <div className="border-t border-line-2 px-4 py-3">
        <Button size="lg" className="w-full" disabled={!ready.length || ready.length !== (picked?.length ?? 0)}
          onClick={() => onAdd(ready.map((p) => ({ foodId: p.foodId!, unitId: p.unitId, amount: p.amount })), eaten)}>
          <Check /> {picked && ready.length !== picked.length ? "Pick a food for every item" : `Add ${ready.length || ""} ${ready.length === 1 ? "item" : "items"}`}
        </Button>
      </div>
    </>
  );
}
