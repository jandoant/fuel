import { ChevronDown } from "lucide-react";
import { cn } from "@/lib/utils";
import type { MicroRow, Micros } from "@/lib/types";
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "./ui/collapsible";

/* Micronutrients section (PRD §7.13, Micros.dc.html): collapsed by default with a one-line summary. */

const num = (v: number) => (v >= 100 ? Math.round(v).toLocaleString("en-US") : v >= 10 ? v.toFixed(0) : v.toFixed(1));

function Row({ r }: { r: MicroRow }) {
  const pct = Math.min(100, r.ratio * 100);
  const bad = r.over || r.low;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-3 gap-y-1">
      <span className="truncate text-[12px] font-bold">{r.name}</span>
      <span className={cn("text-[11px] font-bold tnum", r.over ? "text-danger" : r.low ? "text-warn" : "text-muted")}>
        {num(r.value)} {r.isLimit ? "≤" : "/"} {num(r.reference)} {r.unit}
        {r.over ? " · over" : r.low ? " · low" : ""}
      </span>
      <div className="col-span-2 h-1.5 overflow-hidden rounded-full bg-track" aria-hidden>
        <div className={cn("h-full rounded-full", bad ? (r.over ? "bg-danger" : "bg-warn") : r.isLimit ? "bg-subtle" : "bg-accent")} style={{ width: `${pct}%` }} />
      </div>
    </div>
  );
}

export function MicrosSection({ micros, framed, title = "Micronutrients", defaultOpen }: { micros: Micros | null; framed?: boolean; title?: string; defaultOpen?: boolean }) {
  return (
    <Collapsible defaultOpen={defaultOpen} className={cn("group", framed && "rounded-[22px] bg-surface p-4 shadow-soft sm:p-5")}>
      <CollapsibleTrigger className={cn("flex w-full items-center justify-between gap-3 text-left", !framed && "rounded-[14px] bg-surface/70 px-3 py-2.5")}>
        <span className="min-w-0">
          <span className="block text-[13px] font-extrabold">{title}</span>
          <span className="block truncate text-[11px] font-semibold text-muted">
            {micros ? `${micros.scopeLabel} · ${micros.summary}` : "no logged days yet"}
          </span>
        </span>
        <ChevronDown className="size-4 shrink-0 text-faint transition-transform group-data-[state=open]:rotate-180" />
      </CollapsibleTrigger>
      {micros && (
        <CollapsibleContent className="pt-3">
          <div className="grid gap-4 sm:grid-cols-2">
            <div className="flex flex-col gap-2.5">
              <div className="text-[11px] font-extrabold uppercase tracking-wide text-subtle">Limits</div>
              {micros.limits.map((r) => <Row key={r.key} r={r} />)}
            </div>
            <div className="flex flex-col gap-2.5">
              <div className="text-[11px] font-extrabold uppercase tracking-wide text-subtle">Vitamins &amp; minerals</div>
              {micros.vitamins.map((r) => <Row key={r.key} r={r} />)}
            </div>
          </div>
          <p className="mt-3 text-[11px] font-semibold text-muted">DGE references · {micros.coverage}</p>
        </CollapsibleContent>
      )}
    </Collapsible>
  );
}
