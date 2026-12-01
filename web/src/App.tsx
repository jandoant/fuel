import * as React from "react";
import { Loader2, Mic, Plus } from "lucide-react";
import { useRoute } from "@/lib/router";
import { store, useStore } from "@/lib/store";
import { engine } from "@/lib/engine";
import { NavContent } from "@/components/nav";
import { ShellContext, useMediaQuery, type AddTarget, type ShellApi } from "@/components/shell-context";
import { AddFoodSheet } from "@/components/add-food";
import { Sheet, SheetContent, SheetTitle } from "@/components/ui/sheet";
import { Toaster } from "@/components/ui/sonner";
import { Button } from "@/components/ui/button";
import { Today } from "@/screens/today";
import { Plan } from "@/screens/plan";
import { CalendarScreen } from "@/screens/calendar";
import { BodyScreen } from "@/screens/body";
import { EnergyScreen } from "@/screens/energy";
import { TrendsScreen } from "@/screens/trends";
import { CheckInScreen } from "@/screens/checkin";
import { RecipesScreen, RecipeDetail, RecipeEditor } from "@/screens/recipes";
import { FoodsScreen, FoodDetailScreen, FoodEditor } from "@/screens/foods";
import { TargetsScreen } from "@/screens/targets";
import { SettingsScreen, StartingScreen } from "@/screens/settings";
import { DataScreen } from "@/screens/data";

/*
 * App shell: a fixed sidebar from 1024 px (desktop, landscape tablet), the phone's drawer below. "Add food" is one
 * sheet for the whole app (bottom sheet on phones, centred panel on wider screens).
 */

function Screen() {
  const r = useRoute();
  const [a, b] = r.parts;
  switch (a) {
    case undefined: return <Today />;
    case "plan": return <Plan />;
    case "calendar": return <CalendarScreen />;
    case "body": return <BodyScreen />;
    case "energy": return <EnergyScreen />;
    case "starting": return <StartingScreen />;
    case "trends": return <TrendsScreen />;
    case "checkin": return <CheckInScreen />;
    case "recipes":
      if (b === "new") return <RecipeEditor />;
      return b ? <RecipeDetail id={b} /> : <RecipesScreen />;
    case "foods":
      if (b === "new") return <FoodEditor />;
      if (b && r.parts[2] === "edit") return <FoodEditor id={b} />;
      return b ? <FoodDetailScreen id={b} /> : <FoodsScreen />;
    case "targets": return <TargetsScreen />;
    case "settings": return <SettingsScreen />;
    case "data": return <DataScreen />;
    default: return <Today />;
  }
}

class Boundary extends React.Component<{ children: React.ReactNode; resetKey: string }, { error: Error | null }> {
  state = { error: null as Error | null };
  static getDerivedStateFromError(error: Error) { return { error }; }
  componentDidUpdate(prev: { resetKey: string }) { if (prev.resetKey !== this.props.resetKey && this.state.error) this.setState({ error: null }); }
  render() {
    if (!this.state.error) return this.props.children;
    return (
      <div className="mx-auto flex max-w-md flex-col gap-3 px-6 py-16 text-center">
        <div className="text-[17px] font-extrabold">Something went wrong on this screen</div>
        <pre className="whitespace-pre-wrap rounded-[14px] bg-surface p-3 text-left text-[11px] text-muted">{this.state.error.message}</pre>
        <Button onClick={() => { location.hash = "#/"; this.setState({ error: null }); }}>Back to Today</Button>
      </div>
    );
  }
}

function Loading({ error }: { error: string | null }) {
  return (
    <div className="grid min-h-dvh place-items-center bg-bg px-6 text-center">
      <div className="flex flex-col items-center gap-3">
        <img src="/icon-512.png" alt="" className="size-16 rounded-[18px] shadow-soft" />
        {error ? (
          <>
            <div className="text-[16px] font-extrabold">Fuel couldn't start</div>
            <p className="max-w-sm text-[13px] font-semibold text-muted">This browser couldn't load the calculation engine (WebAssembly). Use a current Chrome, Edge, Firefox or Safari.</p>
            <pre className="text-[11px] text-subtle">{error}</pre>
          </>
        ) : <Loader2 className="size-5 animate-spin text-muted" />}
      </div>
    </div>
  );
}

export function App() {
  const ready = useStore((s) => s.ready);
  const engineError = useStore((s) => s.engineError);
  const wide = useMediaQuery("(min-width: 1024px)");
  const [navOpen, setNavOpen] = React.useState(false);
  const [add, setAdd] = React.useState<{ target: AddTarget; voice?: boolean; n: number } | null>(null);
  const route = useRoute();
  const api = React.useMemo<ShellApi>(() => ({
    wide,
    openNav: () => setNavOpen(true),
    openAddFood: (target, opts) => setAdd({ target, voice: opts?.voice, n: Date.now() }),
  }), [wide]);

  if (!ready) return <Loading error={engineError} />;

  const quickAdd = (voice: boolean) => {
    const today = new Date();
    const slotId = engine.query<string>("defaultSlot", { time: `${String(today.getHours()).padStart(2, "0")}:${String(today.getMinutes()).padStart(2, "0")}` });
    const date = route.parts[0] === "plan" && route.params.get("date") ? route.params.get("date")! : undefined;
    api.openAddFood({ kind: "plan", date: date ?? store.getState().today, slotId }, { voice });
  };
  const showFab = ["", "plan", "calendar"].includes(route.parts[0] ?? "");

  return (
    <ShellContext.Provider value={api}>
      <div className="min-h-dvh bg-bg text-ink">
        {wide && (
          <aside className="fixed inset-y-0 left-0 z-30 w-[272px] overflow-y-auto border-r border-line bg-bg">
            <NavContent />
          </aside>
        )}
        {!wide && (
          <Sheet open={navOpen} onOpenChange={setNavOpen}>
            <SheetContent side="left" hideClose aria-describedby={undefined}>
              <SheetTitle className="sr-only">Menu</SheetTitle>
              <NavContent onNavigate={() => setNavOpen(false)} />
            </SheetContent>
          </Sheet>
        )}
        <main className={wide ? "pl-[272px]" : ""}>
          <Boundary resetKey={route.path}><Screen /></Boundary>
        </main>
        {showFab && (
          <div className="fixed bottom-5 right-5 z-20 flex flex-col items-end gap-3 lg:bottom-8 lg:right-8">
            <button onClick={() => quickAdd(true)} aria-label="Add food by voice (German)"
              className="grid size-12 place-items-center rounded-full bg-surface text-ink shadow-lift hover:bg-line-2"><Mic className="size-5" /></button>
            <button onClick={() => quickAdd(false)} aria-label="Add food"
              className="flex h-14 items-center gap-2 rounded-full bg-accent px-5 text-[15px] font-extrabold text-white shadow-lift hover:brightness-95">
              <Plus className="size-5" strokeWidth={2.75} /> Add food
            </button>
          </div>
        )}
        {add && <AddFoodSheet key={add.n} target={add.target} voice={add.voice} onClose={() => setAdd(null)} />}
        <Toaster />
      </div>
    </ShellContext.Provider>
  );
}
