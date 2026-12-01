import * as React from "react";
import { fmt } from "@/lib/format";
import { cn } from "@/lib/utils";
import type { Line, Summary } from "@/lib/types";
import { CalorieBar, MACROS, toneText } from "./fuel";

/*
 * The calories + macros overview on Today and the meal plan, as one panel that collapses while you scroll.
 * The panel is sticky with a negative top, so it slides up until only its bottom strip is left on screen. Over that
 * distance the full content fades out and the compact bar (calories + four macro bars) fades in in the same strip,
 * driven by the scroll position, so it runs both ways and never shows both states at full strength.
 * Must be a direct child of the page column (its sticky range is its parent).
 */

const GAP = 8; // space above the collapsed bar

export function CollapsingOverview({ summary, label, className, children, collapsedTop }: {
  summary: Summary; label: string; className?: string; children: React.ReactNode;
  /** Extra row shown above the compact bar once collapsed (the plan's week days). */
  collapsedTop?: React.ReactNode;
}) {
  const card = React.useRef<HTMLElement>(null);
  const strip = React.useRef<HTMLDivElement>(null);
  const [sizes, setSizes] = React.useState({ full: 0, strip: 0 });
  const [p, setP] = React.useState(0);

  React.useLayoutEffect(() => {
    const measure = () => setSizes({ full: card.current?.offsetHeight ?? 0, strip: strip.current?.offsetHeight ?? 0 });
    const ro = new ResizeObserver(measure);
    if (card.current) ro.observe(card.current);
    if (strip.current) ro.observe(strip.current);
    measure();
    return () => ro.disconnect();
  }, []);

  const range = Math.max(1, sizes.full - sizes.strip - GAP);
  React.useEffect(() => {
    let frame = 0;
    const check = () => {
      frame = 0;
      const top = card.current?.getBoundingClientRect().top ?? 0;
      setP(Math.max(0, Math.min(1, -top / range)));
    };
    const onScroll = () => { if (!frame) frame = requestAnimationFrame(check); };
    check();
    window.addEventListener("scroll", onScroll, { passive: true });
    window.addEventListener("resize", onScroll);
    return () => { window.removeEventListener("scroll", onScroll); window.removeEventListener("resize", onScroll); cancelAnimationFrame(frame); };
  }, [range]);

  // The full content is gone by 60 % of the way, the bar arrives from 40 %: a short cross-fade, never both solid.
  const fullOpacity = Math.max(0, 1 - p / 0.6);
  const barOpacity = Math.max(0, Math.min(1, (p - 0.4) / 0.6));
  const collapsed = p > 0.5;

  return (
    <section
      ref={card}
      className="sticky z-10 overflow-hidden rounded-[22px] bg-surface shadow-soft"
      style={{ top: sizes.full ? GAP + sizes.strip - sizes.full : undefined }}
    >
      <div className={cn("p-4 sm:p-5", className)} style={{ opacity: fullOpacity }} aria-hidden={collapsed} inert={collapsed}>
        {children}
      </div>
      <div ref={strip} className="pointer-events-none absolute inset-x-0 bottom-0 bg-surface" style={{ opacity: barOpacity }}>
        {collapsedTop && (
          <div className={cn("px-3 pt-2.5", collapsed && "pointer-events-auto")} aria-hidden={!collapsed} inert={!collapsed}>{collapsedTop}</div>
        )}
        <button
          onClick={() => window.scrollTo({ top: 0, behavior: "smooth" })}
          aria-label={`${label}, back to the full overview`}
          aria-hidden={!collapsed}
          tabIndex={collapsed ? 0 : -1}
          className={cn("flex w-full flex-col gap-2 px-4 py-2.5 text-left", collapsed && "pointer-events-auto")}
        >
          <CompactSummary summary={summary} />
        </button>
      </div>
    </section>
  );
}

function CompactSummary({ summary }: { summary: Summary }) {
  const cal = summary.calories;
  const lines: Line[] = [summary.protein, summary.fat, summary.carbs, summary.fiber];
  return (
    <>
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
    </>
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
