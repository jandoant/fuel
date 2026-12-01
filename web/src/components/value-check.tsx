import { AlertTriangle, Pencil } from "lucide-react";
import { fmt } from "@/lib/format";
import { cn } from "@/lib/utils";
import { Button } from "./ui/button";

/*
 * Hint for values that can't be right (decision #61). The check itself runs in the engine (FoodQuality); this only
 * shows the result and offers the way to fix it. A fix is saved as the user's own value and the food then lives in
 * My foods, so later searches use the corrected version.
 */
export function ValueIssues({ issues, kcal, macroKcal, onFix, className }: {
  issues: string[]; kcal: number | null; macroKcal: number | null; className?: string;
  /** Shown with the "Open Food Facts is edited by anyone" note; leave out inside the editor itself. */
  onFix?: () => void;
}) {
  if (!issues.length) return null;
  const mismatch = kcal != null && macroKcal != null && issues.some((i) => i.startsWith("Calories"));
  return (
    <div role="note" className={cn("flex items-start gap-2.5 rounded-[12px] bg-warn-bg px-3 py-2.5 text-[12px] font-semibold text-warn", className)}>
      <AlertTriangle className="mt-px size-4 shrink-0" />
      <div className="min-w-0 flex-1">
        <div className="font-bold">These values look wrong: {issues.join(" · ").toLowerCase().replace(/^./, (c) => c.toUpperCase())}.</div>
        {mismatch && <div className="mt-0.5">Energy is {fmt(kcal!)} kcal, but protein, fat and carbs add up to about {fmt(macroKcal!)} kcal.</div>}
        {onFix && <div className="mt-0.5 font-medium">Check the package and fix them. Your version is kept in My foods and used from then on.</div>}
      </div>
      {onFix && <Button size="sm" variant="outline" onClick={onFix} className="shrink-0"><Pencil /> Fix values</Button>}
    </div>
  );
}
