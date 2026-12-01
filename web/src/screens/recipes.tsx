import * as React from "react";
import { CalendarPlus, Heart, Pencil, Plus, Search, Trash2, X } from "lucide-react";
import { toast } from "sonner";
import { engine } from "@/lib/engine";
import { back, navigate } from "@/lib/router";
import { store, useQuery, useStore } from "@/lib/store";
import { fmt, relativeDay } from "@/lib/format";
import type { Micros, Numbers, Recipe, Slot } from "@/lib/types";
import { Card, Empty, MACROS, MacroText, Page, Pill, ScreenHeader } from "@/components/fuel";
import { AmountStepper, mutate } from "@/components/entry";
import { MicrosSection } from "@/components/micros";
import { useShell } from "@/components/shell-context";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";

/* Recipes (PRD §7.10–7.11, Recipes.dc.html, RecipeDetail.dc.html). Recipes are templates; planning makes a copy. */

export const TAGS = [{ id: "BREAKFAST", label: "Breakfast" }, { id: "MAIN", label: "Main" }, { id: "SNACK", label: "Snack" }];
const tagLabel = (t: string) => TAGS.find((x) => x.id === t)?.label ?? t;

export function RecipesScreen() {
  const [q, setQ] = React.useState("");
  const [tag, setTag] = React.useState("ALL");
  const list = useQuery<Recipe[]>("recipes", { q, tag });
  const total = useQuery<Recipe[]>("recipes", {}).length;
  return (
    <Page wide>
      <ScreenHeader title="Recipes" subtitle={`${total} templates`} right={<Button onClick={() => navigate("/recipes/new")}><Plus /> New recipe</Button>} />
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
        <div className="relative sm:w-[320px]">
          <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-subtle" />
          <Input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search recipes" aria-label="Search recipes" className="pl-9" />
        </div>
        <div className="flex gap-1.5 overflow-x-auto scrollbar-none">
          {[{ id: "ALL", label: "All" }, { id: "FAVORITES", label: "Favorites" }, ...TAGS].map((t) => <Pill key={t.id} active={tag === t.id} onClick={() => setTag(t.id)}>{t.label}</Pill>)}
        </div>
      </div>
      {list.length === 0 ? (
        <Empty title={total ? "No recipe matches" : "No recipes yet"} action={!total && <Button onClick={() => navigate("/recipes/new")}><Plus /> New recipe</Button>}>
          {!total && "A recipe is a template of ingredients at their usual amounts. Planning it makes your own copy for that day."}
        </Empty>
      ) : (
        <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
          {list.map((r) => (
            <button key={r.id} onClick={() => navigate(`/recipes/${r.id}`)} className="flex flex-col gap-2 rounded-[18px] border-[1.5px] border-recipe-line bg-surface p-4 text-left shadow-soft hover:bg-recipe-bg/40">
              <div className="flex items-start justify-between gap-2">
                <span className="flex min-w-0 items-center gap-1.5">
                  <span className="truncate text-[15px] font-extrabold">{r.name}</span>
                  {r.favourite && <Heart className="size-3.5 shrink-0 fill-danger text-danger" />}
                </span>
                <span className="shrink-0 text-[14px] font-extrabold tnum">{r.missingValues ? "?" : fmt(r.numbers.kcal)} <span className="text-[11px] font-semibold text-muted">kcal</span></span>
              </div>
              <div className="text-[12px] font-semibold text-muted">{[...r.tags.map(tagLabel), `${r.ingredientCount} ingredients`, r.usage ? `planned ${r.usage}×` : null].filter(Boolean).join(" · ")}</div>
              <MacroText n={r.numbers} />
            </button>
          ))}
        </div>
      )}
    </Page>
  );
}

export function RecipeEditor() {
  const [name, setName] = React.useState("");
  const [tags, setTags] = React.useState<string[]>([]);
  const create = () => {
    const c = mutate("createRecipe", { name, tags, portions: [] });
    if (c.id) navigate(`/recipes/${c.id}`, true);
  };
  return (
    <Page>
      <ScreenHeader title="New recipe" backTo="/recipes" />
      <Card className="flex flex-col gap-4">
        <div className="grid gap-1.5"><Label htmlFor="r-name">Name</Label><Input id="r-name" autoFocus value={name} onChange={(e) => setName(e.target.value)} placeholder="e.g. Overnight oats" onKeyDown={(e) => e.key === "Enter" && create()} /></div>
        <div className="grid gap-1.5">
          <Label>Tags</Label>
          <div className="flex flex-wrap gap-1.5">{TAGS.map((t) => <Pill key={t.id} active={tags.includes(t.id)} onClick={() => setTags(tags.includes(t.id) ? tags.filter((x) => x !== t.id) : [...tags, t.id])}>{t.label}</Pill>)}</div>
        </div>
        <p className="text-[12px] font-semibold text-muted">Next you add the ingredients at their usual amounts.</p>
        <Button onClick={create} disabled={!name.trim()} className="self-start">Create recipe</Button>
      </Card>
    </Page>
  );
}

function Breakdown({ n }: { n: Numbers }) {
  const kcal = Math.max(1, n.p * 4 + n.f * 9 + n.c * 4);
  const vals = [n.p, n.f, n.c, n.fib];
  const share = [(n.p * 4) / kcal, (n.f * 9) / kcal, (n.c * 4) / kcal, n.fib / 30];
  return (
    <div className="flex flex-col gap-2">
      {MACROS.map((m, i) => (
        <div key={m.key} className="grid grid-cols-[64px_minmax(0,1fr)_52px] items-center gap-2 text-[12px]">
          <span className="font-extrabold" style={{ color: m.color }}>{m.name}</span>
          <span className="h-2 overflow-hidden rounded-full" style={{ background: m.tint }}><span className="block h-full rounded-full" style={{ width: `${Math.min(100, share[i] * 100)}%`, background: m.color }} /></span>
          <span className="text-right font-bold tnum">{vals[i]} g</span>
        </div>
      ))}
      <p className="text-[11px] font-medium text-subtle">Bars: share of calories · fiber: share of 30 g goal</p>
    </div>
  );
}

export function RecipeDetail({ id }: { id: string }) {
  const data = useQuery<{ recipe: Recipe; micros: Micros } | null>("recipe", { id });
  const { openAddFood } = useShell();
  const [dialog, setDialog] = React.useState<null | "rename" | "plan" | "today" | "delete">(null);
  if (!data) return <Page><ScreenHeader title="Recipe" backTo="/recipes" /><Empty title="This recipe no longer exists" /></Page>;
  const r = data.recipe;
  const portions = r.ingredients.map((i) => ({ foodId: i.foodId, unitId: i.unitId, amount: i.amount }));
  const setIngredient = (idx: number, unitId: string, amount: number) =>
    mutate("setRecipeIngredients", { id, portions: portions.map((p, j) => (j === idx ? { ...p, unitId, amount } : p)) });
  const remove = (idx: number) => mutate("setRecipeIngredients", { id, portions: portions.filter((_, j) => j !== idx) });
  const toggleTag = (t: string) => mutate("updateRecipe", { id, tags: r.tags.includes(t) ? r.tags.filter((x) => x !== t) : [...r.tags, t] });
  return (
    <Page wide>
      <ScreenHeader title={r.name} subtitle={[...r.tags.map(tagLabel), `${r.ingredientCount} ingredients`].join(" · ")} backTo="/recipes"
        right={<>
          <Button variant="ghost" size="icon" aria-label="Rename recipe" onClick={() => setDialog("rename")}><Pencil /></Button>
          <Button variant="ghost" size="icon" aria-label={r.favourite ? "Remove from favourites" : "Add to favourites"} onClick={() => mutate("updateRecipe", { id, favourite: !r.favourite })}>
            <Heart className={r.favourite ? "fill-danger text-danger" : ""} />
          </Button>
        </>} />
      <p className="rounded-[14px] bg-recipe-bg px-3.5 py-2.5 text-[12px] font-semibold text-recipe">
        <b>This is a template.</b> Planning it creates your own copy for that day. Editing here never changes meals you already planned.
      </p>
      <div className="grid gap-4 lg:grid-cols-[minmax(0,7fr)_minmax(0,5fr)] lg:items-start">
        <Card className="flex flex-col gap-1">
          <div className="mb-1 flex items-baseline justify-between">
            <h2 className="text-[15px] font-extrabold">Ingredients <span className="text-[12px] font-semibold text-muted">default amounts</span></h2>
            <span className="text-[14px] font-extrabold tnum">{fmt(r.numbers.kcal)} kcal</span>
          </div>
          {r.ingredients.length === 0 && <p className="py-4 text-[13px] font-semibold text-muted">No ingredients yet.</p>}
          {r.ingredients.map((p, i) => (
            <div key={p.id} className="flex flex-col gap-1.5 border-b border-line-2 py-2.5 last:border-b-0">
              <div className="flex items-center justify-between gap-2">
                <span className="flex min-w-0 items-center gap-1.5">
                  <a href={`#/foods/${p.foodId}`} className="truncate text-[13px] font-bold hover:underline">{p.name}</a>
                  {!p.hasEnergy && <Badge variant="warning">kcal missing</Badge>}
                </span>
                <span className="flex shrink-0 items-center gap-2">
                  <MacroText n={p.numbers} kcal />
                  <button aria-label={`Remove ${p.name}`} onClick={() => remove(i)} className="grid size-6 place-items-center rounded-full text-faint hover:bg-line-2 hover:text-danger"><X className="size-3.5" /></button>
                </span>
              </div>
              <AmountStepper foodId={p.foodId} unitId={p.unitId} amount={p.amount} units={p.units} name={p.name} onChange={(u, a) => setIngredient(i, u, a)} />
            </div>
          ))}
          <Button variant="link" size="sm" className="self-start px-0 text-recipe" onClick={() => openAddFood({ kind: "recipe", recipeId: id, title: r.name })}><Plus /> Add ingredient</Button>
        </Card>
        <div className="flex flex-col gap-4">
          <Card className="flex flex-col gap-3">
            <div className="flex items-baseline justify-between">
              <h2 className="text-[15px] font-extrabold">Per serving</h2>
              <span className="text-[12px] font-semibold text-muted">with default amounts</span>
            </div>
            <Breakdown n={r.numbers} />
            <div className="grid grid-cols-2 gap-2 pt-1">
              <Button variant="outline" disabled={!r.ingredients.length} onClick={() => setDialog("plan")}><CalendarPlus /> Plan…</Button>
              <Button disabled={!r.ingredients.length} onClick={() => setDialog("today")}>Add to today</Button>
            </div>
          </Card>
          <Card className="flex flex-col gap-2">
            <Label>Tags</Label>
            <div className="flex flex-wrap gap-1.5">{TAGS.map((t) => <Pill key={t.id} active={r.tags.includes(t.id)} onClick={() => toggleTag(t.id)}>{t.label}</Pill>)}</div>
          </Card>
          <MicrosSection micros={data.micros} framed title="Micronutrients per serving" />
          <Button variant="link" size="sm" className="self-start text-danger" onClick={() => setDialog("delete")}><Trash2 /> Delete recipe</Button>
        </div>
      </div>
      {dialog === "rename" && <RenameDialog name={r.name} onSave={(n) => mutate("updateRecipe", { id, name: n })} onClose={() => setDialog(null)} />}
      {(dialog === "plan" || dialog === "today") && <PlanRecipeDialog recipe={r} pickDate={dialog === "plan"} onClose={() => setDialog(null)} />}
      {dialog === "delete" && (
        <Dialog open onOpenChange={(o) => !o && setDialog(null)}>
          <DialogContent>
            <DialogHeader><DialogTitle>Delete {r.name}?</DialogTitle><DialogDescription>The template is removed. Entries already planned keep their own ingredients.</DialogDescription></DialogHeader>
            <DialogFooter>
              <Button variant="outline" onClick={() => setDialog(null)}>Cancel</Button>
              <Button variant="destructive" onClick={() => { if (!mutate("deleteRecipe", { id }, "Recipe deleted. Planned entries keep their own copies.").error) back("/recipes"); }}>Delete</Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      )}
    </Page>
  );
}

export function RenameDialog({ name, onSave, onClose, title = "Rename" }: { name: string; onSave: (n: string) => void; onClose: () => void; title?: string }) {
  const [v, setV] = React.useState(name);
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <DialogHeader><DialogTitle>{title}</DialogTitle></DialogHeader>
        <Input autoFocus value={v} onChange={(e) => setV(e.target.value)} aria-label="Name" onKeyDown={(e) => { if (e.key === "Enter" && v.trim()) { onSave(v); onClose(); } }} />
        <DialogFooter>
          <Button variant="outline" onClick={onClose}>Cancel</Button>
          <Button disabled={!v.trim()} onClick={() => { onSave(v); onClose(); }}>Save</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

function PlanRecipeDialog({ recipe, pickDate, onClose }: { recipe: Recipe; pickDate: boolean; onClose: () => void }) {
  const today = useStore((s) => s.today);
  const slots = useQuery<Slot[]>("slots").filter((s) => s.enabled);
  const [date, setDate] = React.useState(today);
  const [slot, setSlot] = React.useState(() => {
    const now = new Date();
    return engine.query<string>("defaultSlot", { time: `${String(now.getHours()).padStart(2, "0")}:${String(now.getMinutes()).padStart(2, "0")}` });
  });
  const go = () => {
    const c = store.mutate("addRecipe", { date, slotId: slot, recipeId: recipe.id });
    if (c.error) { toast.error(c.error); return; }
    toast(`Planned ${recipe.name} · ${relativeDay(date, today)}`, { action: { label: "Open", onClick: () => navigate(`/plan?date=${date}`) } });
    onClose();
  };
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <DialogHeader><DialogTitle>{pickDate ? "Plan recipe" : "Add to today"}</DialogTitle><DialogDescription>Adds your own copy of {recipe.name}.</DialogDescription></DialogHeader>
        {pickDate && <div className="grid gap-1.5"><Label htmlFor="plan-date">Day</Label><Input id="plan-date" type="date" value={date} onChange={(e) => setDate(e.target.value)} /></div>}
        <div className="grid gap-1.5">
          <Label>Meal</Label>
          <Select value={slot} onValueChange={setSlot}>
            <SelectTrigger><SelectValue /></SelectTrigger>
            <SelectContent>{slots.map((s) => <SelectItem key={s.id} value={s.id}>{s.name}</SelectItem>)}</SelectContent>
          </Select>
        </div>
        <DialogFooter>
          <Button variant="outline" onClick={onClose}>Cancel</Button>
          <Button onClick={go} disabled={!date}>{pickDate ? "Plan" : "Add"}</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

