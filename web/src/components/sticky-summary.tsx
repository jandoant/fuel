import * as React from "react";
import { fmt } from "@/lib/format";
import { cn } from "@/lib/utils";
import type { Line, Summary } from "@/lib/types";
import { CalorieBar, MACROS, toneText } from "./fuel";

/*
 * Compact calories + macros bar that sticks to the top as soon as the full overview starts to scroll out of view
 * (Today and the meal plan). Tapping it scrolls back up to the full panel.
 */

/** True as soon as the element's top edge has scrolled above the top of the window (it starts to leave the view). */
export function useScrolledPast<T extends HTMLElement>(): [React.RefObject<T | null>, boolean] {
  const ref = React.useRef<T>(null);
  const [past, setPast] = React.useState(false);
  React.useEffect(() => {
    let frame = 0;
    const check = () => {
      frame = 0;
      const el = ref.current;
      if (el) setPast(el.getBoundingClientRect().top < 0);
    };
    const onScroll = () => { if (!frame) frame = requestAnimationFrame(check); };
    check();
    window.addEventListener("scroll", onScroll, { passive: true });
    window.addEventListener("resize", onScroll);
    return () => { window.removeEventListener("scroll", onScroll); window.removeEventListener("resize", onScroll); cancelAnimationFrame(frame); };
  }, []);
  return [ref, past];
}

export function StickySummary({ summary, show, label }: { summary: Summary; show: boolean; label: string }) {
  const cal = summary.calories;
  const lines: Line[] = [summary.protein, summary.fat, summary.carbs, summary.fiber];
  return (
    // Zero-height sticky anchor: takes no room in the layout (the -mb cancels the page gap), the bar hangs below it.
    <div className="sticky top-0 z-10 -mb-4 h-0">
      <div className={cn("absolute inset-x-0 top-0 bg-bg pt-2 transition-opacity duration-200", show ? "opacity-100" : "pointer-events-none opacity-0")}>
      <button
        onClick={() => window.scrollTo({ top: 0, behavior: "smooth" })}
        aria-label={`${label}, back to the full overview`}
        aria-hidden={!show}
        tabIndex={show ? 0 : -1}
        className={cn(
          "flex w-full flex-col gap-2 rounded-[18px] border border-line bg-surface/95 px-4 py-2.5 text-left shadow-lift backdrop-blur transition-all duration-200",
          show ? "translate-y-0 opacity-100" : "pointer-events-none -translate-y-3 opacity-0",
        )}
      >
        <div className="flex items-center gap-3">
          <span className="text-[13px] font-extrabold">Calories</span>
          <div className="min-w-0 flex-1"><CalorieBar eaten={cal.eaten} planned={cal.planned} zone={cal.zone} height={6} /></div>
          <span className="shrink-0 text-[12px] font-semibold text-muted tnum">
            <b className="font-extrabold text-ink">{fmt(cal.planned)}</b>{cal.zone ? ` / ${fmt(cal.zone.target)}` : ""} kcal
          </span>
        </div>
        <div className="grid grid-cols-4 gap-3">
          {MACROS.map((m, i) => <MiniLine key={m.key} short={m.short} name={m.name} color={m.color} line={lines[i]} />)}
        </div>
      </button>
      </div>
    </div>
  );
}

function MiniLine({ short, name, color, line }: { short: string; name: string; color: string; line: Line }) {
  const r = line.range;
  const max = Math.max(r ? (r.max ?? r.min * 1.4) * 1.2 : 0, line.planned * 1.1, 1);
  const pct = (v: number) => `${Math.min(100, (v / max) * 100)}%`;
  const off = line.status.tone !== "ok" && line.status.tone !== "none";
  return (
    <div className="flex min-w-0 flex-col gap-1">
      <div className="flex items-baseline justify-between gap-1 text-[11px] font-semibold">
        <span className="truncate font-extrabold" style={{ color }}><span className="sm:hidden">{short}</span><span className="hidden sm:inline">{name}</span></span>
        <span className="shrink-0 text-muted tnum"><span className={cn("font-extrabold", off ? toneText[line.status.tone] : "text-ink")}>{fmt(line.planned)}</span>{r ? `/${fmt(r.min)}` : ""}</span>
      </div>
      <div className="relative h-1.5 overflow-hidden rounded-full bg-track" aria-hidden>
        <div className="absolute inset-y-0 left-0 rounded-full" style={{ width: pct(line.planned), background: color, opacity: 0.85 }} />
        {r && <div className="hatch absolute inset-y-0" style={{ left: pct(r.min), width: r.max != null ? `calc(${pct(r.max)} - ${pct(r.min)})` : `calc(100% - ${pct(r.min)})` }} />}
      </div>
    </div>
  );
}
