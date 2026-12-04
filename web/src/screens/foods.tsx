import * as React from "react";
import { EyeOff, Heart, Pencil, Plus, Search, Star, Trash2 } from "lucide-react";
import { back, navigate, useRoute } from "@/lib/router";
import { useQuery } from "@/lib/store";
import { fmt } from "@/lib/format";
import { cn } from "@/lib/utils";
import type { FoodDetail, ListItem, Unit } from "@/lib/types";
import { Card, Empty, MacroText, Page, Pill, ScreenHeader } from "@/components/fuel";
import { mutate } from "@/components/entry";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { ValueIssues } from "@/components/value-check";
import { VerifiedBadge, VerifiedSwitch } from "@/components/add-food";

/* My foods (PRD §7.12), food detail with serving units, and the food editor (new product or own values). */

const NUTRIENTS: { key: string; label: string; unit: string; indent?: boolean; main?: boolean }[] = [
  { key: "ENERGY", label: "Energy", unit: "kcal", main: true }, { key: "PROTEIN", label: "Protein", unit: "g", main: true },
  { key: "FAT", label: "Fat", unit: "g", main: true }, { key: "SAT_FAT", label: "of which saturated", unit: "g", indent: true },
  { key: "CARBS", label: "Carbohydrates", unit: "g", main: true }, { key: "SUGAR", label: "of which sugars", unit: "g", indent: true },
  { key: "FIBER", label: "Fibre", unit: "g", main: true }, { key: "SALT", label: "Salt", unit: "g" },
  { key: "POTASSIUM", label: "Potassium", unit: "mg" }, { key: "CALCIUM", label: "Calcium", unit: "mg" }, { key: "MAGNESIUM", label: "Magnesium", unit: "mg" },
  { key: "IRON", label: "Iron", unit: "mg" }, { key: "ZINC", label: "Zinc", unit: "mg" }, { key: "VITAMIN_C", label: "Vitamin C", unit: "mg" },
  { key: "VITAMIN_D", label: "Vitamin D", unit: "µg" }, { key: "VITAMIN_B12", label: "Vitamin B12", unit: "µg" }, { key: "FOLATE", label: "Folate", unit: "µg" },
];
const num = (v: number | null) => (v == null ? "—" : v >= 100 ? fmt(v) : v >= 10 ? v.toFixed(1).replace(/\.0$/, "") : v.toFixed(2).replace(/0$/, "").replace(/\.0$/, ""));

export function FoodsScreen() {
  const [q, setQ] = React.useState("");
  const [tab, setTab] = React.useState("mine");
  const items = useQuery<ListItem[]>("foods", { tab, q, recipes: false, limit: 300 });
  return (
    <Page wide>
      <ScreenHeader title="My foods" subtitle="Products you created, saved from Open Food Facts or edited" right={<Button onClick={() => navigate("/foods/new")}><Plus /> New product</Button>} />
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
        <div className="relative sm:w-[320px]">
          <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-subtle" />
          <Input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search foods" aria-label="Search foods" className="pl-9" />
        </div>
        {!q && <div className="flex gap-1.5 overflow-x-auto scrollbar-none">
          {[["mine", "Created by you"], ["favorites", "Favorites"], ["recent", "Recent"], ["all", "All"]].map(([id, l]) => <Pill key={id} active={tab === id} onClick={() => setTab(id)}>{l}</Pill>)}
        </div>}
      </div>
      {items.length === 0 ? (
        <Empty title={q ? "No food matches" : tab === "mine" ? "No own products yet" : "Nothing here yet"}>
          {tab === "mine" && !q && "Create a product with its label values, or add one from Open Food Facts in “Add food”."}
        </Empty>
      ) : (
        <Card className="grid gap-x-6 p-2 sm:p-3 lg:grid-cols-2">
          {items.map((it) => (
            <button key={it.id} onClick={() => navigate(`/foods/${it.id}`)} className="flex items-center gap-3 rounded-[14px] px-2.5 py-2.5 text-left hover:bg-bg">
              <span className="grid size-9 shrink-0 place-items-center rounded-[11px] bg-bg text-[13px] font-extrabold text-muted">{it.name.slice(0, 1).toUpperCase()}</span>
              <span className="min-w-0 flex-1">
                <span className="flex items-center gap-1.5"><span className="truncate text-[14px] font-bold">{it.name}</span>{it.favourite && <Heart className="size-3 shrink-0 fill-danger text-danger" />}{it.trusted && <VerifiedBadge byYou={it.verified} />}{it.custom && <Badge variant="outline">own</Badge>}</span>
                <span className="block truncate text-[11px] font-semibold text-muted">{[it.brand, it.amountLabel].filter(Boolean).join(" · ")}</span>
              </span>
              <span className="flex shrink-0 flex-col items-end">
                <span className="text-[13px] font-extrabold tnum">{it.hasEnergy ? `${fmt(it.numbers.kcal)} kcal` : <Badge variant="warning">kcal missing</Badge>}</span>
                <MacroText n={it.numbers} className="text-[10px]" />
              </span>
            </button>
          ))}
        </Card>
      )}
    </Page>
  );
}

export function FoodDetailScreen({ id }: { id: string }) {
  const d = useQuery<FoodDetail | null>("food", { id });
  const [hide, setHide] = React.useState(false);
  const [addUnit, setAddUnit] = React.useState(false);
  if (!d) return <Page><ScreenHeader title="Food" backTo="/foods" /><Empty title="This food no longer exists" /></Page>;
  const f = d.food;
  const twoCols = d.servingLabel !== "100 g";
  return (
    <Page wide>
      <ScreenHeader title={f.name} subtitle={[f.brand, f.source === "BUILT_IN" ? "Verified · USDA values" : f.sourceLabel, f.verified ? "Verified by you" : null, f.barcode].filter(Boolean).join(" · ")} backTo="/foods"
        right={<>
          <Button variant="ghost" size="icon" aria-label={f.favourite ? "Remove from favourites" : "Add to favourites"} onClick={() => mutate("setFavourite", { foodId: id, favourite: !f.favourite })}>
            <Heart className={f.favourite ? "fill-danger text-danger" : ""} />
          </Button>
          <Button variant="outline" size="sm" onClick={() => navigate(`/foods/${id}/edit`)}><Pencil /> Edit values</Button>
        </>} />
      {f.missing.length > 0 && <p className="rounded-[12px] bg-warn-bg px-3 py-2 text-[12px] font-semibold text-warn">{f.missing.join(", ")} missing — fill in under “Edit values”.</p>}
      <ValueIssues issues={f.issues} kcal={f.hasEnergy ? f.per100.kcal : null} macroKcal={f.macroKcal} onFix={() => navigate(`/foods/${id}/edit`)} />
      <div className="grid gap-4 lg:grid-cols-[minmax(0,7fr)_minmax(0,5fr)] lg:items-start">
        <Card>
          <div className={cn("grid gap-y-0 text-[13px]", twoCols ? "grid-cols-[minmax(0,1fr)_80px_96px]" : "grid-cols-[minmax(0,1fr)_96px]")}>
            <span className="pb-2 text-[11px] font-extrabold uppercase tracking-wide text-subtle">Nutrition</span>
            <span className="pb-2 text-right text-[11px] font-extrabold uppercase tracking-wide text-subtle">100 g</span>
            {twoCols && <span className="truncate pb-2 text-right text-[11px] font-extrabold uppercase tracking-wide text-subtle">{d.servingLabel}</span>}
            {d.nutrients.map((n) => (
              <React.Fragment key={n.key}>
                <span className={cn("border-t border-line-2 py-1.5", n.indent ? "pl-4 text-muted" : "font-semibold")}>{n.label}{n.overridden && <span className="ml-1.5 text-[10px] font-bold text-accent-text">edited</span>}</span>
                <span className="border-t border-line-2 py-1.5 text-right tnum">{n.per100 == null ? <span className="text-faint">—</span> : `${num(n.per100)} ${n.unit}`}</span>
                {twoCols && <span className="border-t border-line-2 py-1.5 text-right font-bold tnum">{n.perServing == null ? <span className="text-faint">—</span> : `${num(n.perServing)} ${n.unit}`}</span>}
              </React.Fragment>
            ))}
          </div>
          {f.source === "OPEN_FOOD_FACTS" && <p className="mt-3 text-[11px] font-medium text-subtle">Data from Open Food Facts (ODbL). Values you change are kept as your own and override the source.</p>}
          {d.sourceNote && <p className="mt-3 text-[11px] font-medium text-subtle">Per 100 g of the edible part, in the state the name says. Source: {d.sourceNote}. Values you change are kept as your own and override the source.</p>}
        </Card>
        <div className="flex flex-col gap-4">
          {f.source !== "BUILT_IN" && (
            <Card><VerifiedSwitch checked={f.verified} onChange={(v) => mutate("setVerified", { foodId: id, verified: v }, v ? "Marked as verified" : "No longer verified")} /></Card>
          )}
          <Card className="flex flex-col gap-1">
            <div className="mb-1 flex items-center justify-between">
              <h2 className="text-[15px] font-extrabold">Serving sizes</h2>
              <Button variant="link" size="sm" onClick={() => setAddUnit(true)}><Plus /> Add</Button>
            </div>
            {f.units.map((u) => <UnitRow key={u.id} foodId={id} u={u} />)}
            <p className="pt-1 text-[11px] font-medium text-subtle">The star marks the size “Add food” starts with.</p>
          </Card>
          <Card className="text-[12px] font-semibold text-muted">
            Used in {d.usedInEntries} planned or eaten {d.usedInEntries === 1 ? "entry" : "entries"} and {d.usedInRecipes} {d.usedInRecipes === 1 ? "recipe" : "recipes"}.
            <Button variant="link" size="sm" className="mt-1 flex px-0 text-danger" onClick={() => setHide(true)}><EyeOff /> Remove from my foods</Button>
          </Card>
        </div>
      </div>
      {addUnit && <UnitDialog foodId={id} onClose={() => setAddUnit(false)} />}
      {hide && (
        <Dialog open onOpenChange={(o) => !o && setHide(false)}>
          <DialogContent>
            <DialogHeader><DialogTitle>Remove {f.name}?</DialogTitle><DialogDescription>It disappears from search and lists. Entries and recipes that use it keep working.</DialogDescription></DialogHeader>
            <DialogFooter>
              <Button variant="outline" onClick={() => setHide(false)}>Cancel</Button>
              <Button variant="destructive" onClick={() => { if (!mutate("hideFood", { foodId: id }, `${f.name} removed`).error) back("/foods"); }}>Remove</Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      )}
    </Page>
  );
}

function UnitRow({ foodId, u }: { foodId: string; u: Unit }) {
  const [edit, setEdit] = React.useState(false);
  const locked = u.source === "BUILT_IN";
  return (
    <div className="flex items-center gap-2 border-b border-line-2 py-2 last:border-b-0">
      <button aria-label={u.isDefault ? `${u.name} is the default` : `Make ${u.name} the default`} onClick={() => !u.isDefault && mutate("setDefaultUnit", { foodId, unitId: u.id })}
        className="grid size-8 place-items-center rounded-full hover:bg-line-2">
        <Star className={cn("size-4", u.isDefault ? "fill-fiber text-fiber" : "text-faint")} />
      </button>
      <span className="min-w-0 flex-1">
        <span className="block truncate text-[13px] font-bold">{u.name}</span>
        <span className="block text-[11px] font-semibold text-muted">{u.isGrams ? `step ${u.step} g` : `${num(u.grams)} g each`}{u.source === "OPEN_FOOD_FACTS" ? " · Open Food Facts" : u.source === "REFERENCE" ? " · typical portion" : ""}</span>
      </span>
      {!locked && <Button variant="ghost" size="iconSm" aria-label={`Edit ${u.name}`} onClick={() => setEdit(true)}><Pencil /></Button>}
      {!locked && !u.isDefault && <Button variant="ghost" size="iconSm" aria-label={`Remove ${u.name}`} onClick={() => mutate("removeUnit", { foodId, unitId: u.id })}><Trash2 /></Button>}
      {edit && <UnitDialog foodId={foodId} unit={u} onClose={() => setEdit(false)} />}
    </div>
  );
}

function UnitDialog({ foodId, unit, onClose }: { foodId: string; unit?: Unit; onClose: () => void }) {
  const [name, setName] = React.useState(unit?.name ?? "");
  const [grams, setGrams] = React.useState(unit ? String(unit.grams) : "");
  const g = Number(grams.replace(",", "."));
  const ok = name.trim() && g > 0;
  const save = () => {
    const c = unit ? mutate("updateUnit", { foodId, unit: { id: unit.id, name, grams: g } }) : mutate("addUnit", { foodId, name, grams: g });
    if (!c.error) onClose();
  };
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <DialogHeader><DialogTitle>{unit ? "Edit serving size" : "Add serving size"}</DialogTitle></DialogHeader>
        <div className="grid grid-cols-[1fr_110px] gap-3">
          <div className="grid gap-1.5"><Label htmlFor="u-name">Name</Label><Input id="u-name" autoFocus value={name} onChange={(e) => setName(e.target.value)} placeholder="e.g. 1 slice" /></div>
          <div className="grid gap-1.5"><Label htmlFor="u-g">Grams</Label><Input id="u-g" inputMode="decimal" value={grams} onChange={(e) => setGrams(e.target.value)} placeholder="30" /></div>
        </div>
        <DialogFooter>
          <Button variant="outline" onClick={onClose}>Cancel</Button>
          <Button disabled={!ok} onClick={save}>Save</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

export function FoodEditor({ id }: { id?: string }) {
  const route = useRoute();
  const d = useQuery<FoodDetail | null>("food", { id: id ?? "" });
  const editing = !!id && !!d;
  const [name, setName] = React.useState(d?.food.name ?? route.params.get("name") ?? "");
  const [brand, setBrand] = React.useState(d?.food.brand ?? "");
  const [vals, setVals] = React.useState<Record<string, string>>(() =>
    Object.fromEntries(Object.entries(d?.values ?? {}).map(([k, v]) => [k, String(Math.round(v * 100) / 100)])));
  const [unitName, setUnitName] = React.useState("");
  const [unitGrams, setUnitGrams] = React.useState("");
  const [more, setMore] = React.useState(editing && NUTRIENTS.some((n) => !n.main && d?.values[n.key] != null));
  const [verified, setVerified] = React.useState(d?.food.verified ?? false);
  const canVerify = d?.food.source !== "BUILT_IN";
  // Open Food Facts and built-in foods keep their source values; edits become the user's own overrides.
  const isOff = d?.food.source === "OPEN_FOOD_FACTS" || d?.food.source === "BUILT_IN";
  const per100 = Object.fromEntries(Object.entries(vals).filter(([, v]) => v.trim() !== "").map(([k, v]) => [k, Number(v.replace(",", "."))]).filter(([, v]) => Number.isFinite(v)));
  // Live check of what is typed (decision #61); the maths runs in the engine.
  const check = useQuery<{ issues: string[]; macroKcal: number | null; complete: boolean }>("foodCheck", { per100 });
  const save = () => {
    if (editing) {
      if (!mutate("updateFood", { foodId: id, name, brand: brand || null, per100, ...(canVerify ? { verified } : {}) }, "Saved").error) back(`/foods/${id}`);
    } else {
      const g = Number(unitGrams.replace(",", "."));
      const units = unitName.trim() && g > 0 ? [{ name: unitName, grams: g }] : [];
      const c = mutate("createFood", { name, brand: brand || null, per100, units, verified }, `${name} created`);
      if (c.id) navigate(`/foods/${c.id}`, true);
    }
  };
  const shown = NUTRIENTS.filter((n) => n.main || n.key === "SAT_FAT" || n.key === "SUGAR" || n.key === "SALT" || more);
  return (
    <Page>
      <ScreenHeader title={editing ? `Edit ${d!.food.name}` : "New product"} backTo={editing ? `/foods/${id}` : "/foods"} />
      <Card className="flex flex-col gap-4">
        <div className="grid gap-3 sm:grid-cols-2">
          <div className="grid gap-1.5"><Label htmlFor="f-name">Name</Label><Input id="f-name" value={name} onChange={(e) => setName(e.target.value)} disabled={isOff} placeholder="e.g. Skyr natur" /></div>
          <div className="grid gap-1.5"><Label htmlFor="f-brand">Brand (optional)</Label><Input id="f-brand" value={brand} onChange={(e) => setBrand(e.target.value)} disabled={isOff} /></div>
        </div>
        {isOff && <p className="text-[12px] font-semibold text-muted">From {d?.food.source === "BUILT_IN" ? "Fuel's built-in foods (USDA)" : "Open Food Facts"}: name and brand stay as they are. Values you change are saved as your own and override the source.</p>}
        <div>
          <div className="mb-2 text-[11px] font-extrabold uppercase tracking-wide text-subtle">Per 100 g</div>
          <div className="grid gap-x-6 gap-y-2 sm:grid-cols-2">
            {shown.map((n) => (
              <label key={n.key} className={cn("flex items-center gap-2", n.indent && "pl-4")}>
                <span className={cn("flex-1 text-[13px]", n.indent ? "text-muted" : "font-semibold")}>{n.label}</span>
                <Input inputMode="decimal" className="h-9 w-24 text-right" value={vals[n.key] ?? ""} aria-label={`${n.label} per 100 g`}
                  placeholder={isOff && d?.sourceValues[n.key] != null ? String(d.sourceValues[n.key]) : ""}
                  onChange={(e) => setVals({ ...vals, [n.key]: e.target.value })} />
                <span className="w-8 text-[12px] font-semibold text-muted">{n.unit}</span>
              </label>
            ))}
          </div>
          {!more && <Button variant="link" size="sm" className="mt-1 px-0" onClick={() => setMore(true)}>Add vitamins and minerals</Button>}
          {check.issues.length > 0 && (
            <div className="mt-3 flex flex-col gap-2">
              <ValueIssues issues={check.issues} kcal={per100.ENERGY ?? null} macroKcal={check.macroKcal} />
              {check.macroKcal != null && per100.ENERGY != null && check.issues.some((i) => i.startsWith("Calories")) && (
                <Button variant="outline" size="sm" className="self-start" onClick={() => setVals({ ...vals, ENERGY: String(check.macroKcal) })}>
                  Use {fmt(check.macroKcal)} kcal from the macros
                </Button>
              )}
            </div>
          )}
        </div>
        {!editing && (
          <div>
            <div className="mb-2 text-[11px] font-extrabold uppercase tracking-wide text-subtle">Serving size (optional)</div>
            <div className="grid grid-cols-[1fr_110px] gap-3">
              <Input value={unitName} onChange={(e) => setUnitName(e.target.value)} placeholder="e.g. 1 cup" aria-label="Serving name" />
              <Input inputMode="decimal" value={unitGrams} onChange={(e) => setUnitGrams(e.target.value)} placeholder="grams" aria-label="Serving grams" />
            </div>
          </div>
        )}
        {canVerify && <VerifiedSwitch checked={verified} onChange={setVerified} />}
        <div className="flex gap-2">
          <Button onClick={save} disabled={!name.trim()}>{editing ? "Save" : "Create product"}</Button>
          <Button variant="outline" onClick={() => back(editing ? `/foods/${id}` : "/foods")}>Cancel</Button>
        </div>
      </Card>
    </Page>
  );
}
