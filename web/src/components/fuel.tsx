import * as React from "react";
import { AlertTriangle, ArrowLeft, Check, ChevronRight, Menu } from "lucide-react";
import { cn } from "@/lib/utils";
import { back } from "@/lib/router";
import { useShell } from "./shell-context";
import type { Line, Numbers, Status, Summary, Tone } from "@/lib/types";
import { fmt } from "@/lib/format";

/* Building blocks of style D (docs/design-system.md), shared by every screen. */

export const MACROS = [
  { key: "protein", short: "P", name: "Protein", color: "var(--color-protein)", soft: "var(--color-protein-soft)", tint: "var(--color-protein-tint)" },
  { key: "fat", short: "F", name: "Fat", color: "var(--color-fat)", soft: "var(--color-fat-soft)", tint: "var(--color-fat-tint)" },
  { key: "carbs", short: "C", name: "Carbs", color: "var(--color-carbs)", soft: "var(--color-carbs-soft)", tint: "var(--color-carbs-tint)" },
  { key: "fiber", short: "Fib", name: "Fiber", color: "var(--color-fiber)", soft: "var(--color-fiber-soft)", tint: "var(--color-fiber-tint)" },
] as const;

export function ScreenHeader({
  title, subtitle, backTo, right, className,
}: { title: React.ReactNode; subtitle?: React.ReactNode; backTo?: string; right?: React.ReactNode; className?: string }) {
  const { openNav, wide } = useShell();
  return (
    <header className={cn("flex items-center gap-3 pb-2", className)}>
      {backTo !== undefined ? (
        <button onClick={() => back(backTo)} aria-label="Back" className="grid size-11 shrink-0 place-items-center rounded-full bg-surface shadow-soft hover:bg-line-2">
          <ArrowLeft className="size-5" />
        </button>
      ) : !wide ? (
        <button onClick={openNav} aria-label="Open menu" className="grid size-11 shrink-0 place-items-center rounded-full bg-surface shadow-soft hover:bg-line-2">
          <Menu className="size-5" />
        </button>
      ) : null}
      <div className="min-w-0 flex-1">
        <h1 className="truncate text-[17px] font-extrabold leading-tight lg:text-[22px]">{title}</h1>
        {subtitle && <div className="truncate text-[12px] font-semibold text-muted lg:text-[13px]">{subtitle}</div>}
      </div>
      {right && <div className="flex shrink-0 items-center gap-2">{right}</div>}
    </header>
  );
}

export function Page({ children, className, wide }: { children: React.ReactNode; className?: string; wide?: boolean }) {
  return (
    <div className={cn("mx-auto flex w-full flex-col gap-4 px-4 pb-24 pt-4 sm:px-6 lg:px-8 lg:pt-6", wide ? "max-w-[1240px]" : "max-w-[880px]", className)}>
      {children}
    </div>
  );
}

export function Card({ className, children, ...props }: React.ComponentProps<"section">) {
  return (
    <section className={cn("rounded-[22px] bg-surface p-4 shadow-soft sm:p-5", className)} {...props}>
      {children}
    </section>
  );
}

export function SectionTitle({ children, right, className }: { children: React.ReactNode; right?: React.ReactNode; className?: string }) {
  return (
    <div className={cn("mb-3 flex items-baseline justify-between gap-3", className)}>
      <h2 className="text-[15px] font-extrabold">{children}</h2>
      {right && <div className="text-[12px] font-semibold text-muted">{right}</div>}
    </div>
  );
}

const toneClass: Record<Tone, string> = {
  ok: "bg-accent-bg text-accent-text",
  warning: "bg-warn-bg text-warn",
  danger: "bg-danger-bg text-danger",
  none: "bg-line-2 text-muted",
};
export const toneText: Record<Tone, string> = { ok: "text-accent-text", warning: "text-warn", danger: "text-danger", none: "text-muted" };

export function StatusChip({ status, text, className }: { status: Status | { tone: Tone }; text?: string; className?: string }) {
  const label = text ?? ("short" in status ? status.short : "");
  return (
    <span className={cn("inline-flex items-center gap-1 whitespace-nowrap rounded-full px-2 py-0.5 text-[10px] font-extrabold", toneClass[status.tone], className)}>
      {status.tone === "danger" && <AlertTriangle className="size-3" aria-hidden />}
      {label}
    </span>
  );
}

/** "P 21 F 9 C 54 Fib 6", colour-coded, always in that order. */
export function MacroText({ n, className, kcal }: { n: Numbers; className?: string; kcal?: boolean }) {
  return (
    <span className={cn("inline-flex shrink-0 items-baseline gap-2 text-[11px] font-bold tnum", className)}>
      {kcal && <span className="text-ink">{fmt(n.kcal)}</span>}
      <span className="text-protein">P {n.p}</span>
      <span className="text-fat">F {n.f}</span>
      <span className="text-carbs">C {n.c}</span>
      <span className="text-fiber">Fib {n.fib}</span>
    </span>
  );
}

export function RoundCheck({ checked, onChange, label, className }: { checked: boolean; onChange: (v: boolean) => void; label: string; className?: string }) {
  return (
    <button
      role="checkbox"
      aria-checked={checked}
      aria-label={label}
      onClick={(e) => { e.stopPropagation(); onChange(!checked); }}
      className={cn("grid size-11 shrink-0 place-items-center", className)}
    >
      <span className={cn("grid size-[26px] place-items-center rounded-full border-2 transition-colors", checked ? "border-accent bg-accent" : "border-check bg-transparent")}>
        <Check className={cn("size-3.5", checked ? "text-white" : "text-transparent")} strokeWidth={3} />
      </span>
    </button>
  );
}

/** Calories on Today and Plan: eaten solid, planned soft, goal zone hatched with two dots above its edges. */
export function CalorieBar({ eaten, planned, zone, height = 10 }: { eaten: number; planned: number; zone: { low: number; high: number } | null; height?: number }) {
  const max = Math.max(zone ? zone.high * 1.15 : 0, planned * 1.05, eaten * 1.05, 1);
  const pct = (v: number) => `${Math.max(0, Math.min(100, (v / max) * 100))}%`;
  return (
    <div aria-hidden>
      <div className="relative mb-[-6px] h-2">
        {zone && <>
          <span className="absolute top-0.5 size-[5px] -translate-x-1/2 rounded-full bg-accent" style={{ left: pct(zone.low) }} />
          <span className="absolute top-0.5 size-[5px] -translate-x-1/2 rounded-full bg-accent" style={{ left: pct(zone.high) }} />
        </>}
      </div>
      <div className="relative overflow-hidden rounded-full bg-track" style={{ height }}>
        <div className="absolute inset-y-0 bg-accent-soft" style={{ left: pct(eaten), width: `calc(${pct(planned)} - ${pct(eaten)})` }} />
        <div className="absolute inset-y-0 left-0 rounded-full bg-accent" style={{ width: pct(eaten) }} />
        {zone && <div className="hatch absolute inset-y-0" style={{ left: pct(zone.low), width: `calc(${pct(zone.high)} - ${pct(zone.low)})` }} />}
      </div>
    </div>
  );
}

/** A macro ring: eaten arc solid, still-planned arc soft, goal range as a thin dark outer arc. */
export function MacroRing({ line, macro, size = 76 }: { line: Line; macro: (typeof MACROS)[number]; size?: number }) {
  const r = 28, outer = 36, c = 2 * Math.PI * r, co = 2 * Math.PI * outer;
  const range = line.range;
  const maxRef = Math.max(range ? (range.max ?? range.min * 1.3) * 1.15 : 0, line.planned * 1.05, line.eaten * 1.05, 1);
  const frac = (v: number) => Math.max(0, Math.min(1, v / maxRef));
  const eat = frac(line.eaten) * c;
  const plan = frac(line.planned) * c;
  const zLo = range ? frac(range.min) : 0;
  const zHi = range ? (range.max != null ? frac(range.max) : 1) : 0;
  const label = `${macro.name}: ${line.eaten} g eaten, ${line.stillPlanned} g more planned${range ? `, goal ${range.text} g` : ""}. ${line.status.short}`;
  return (
    <div className="flex flex-col items-center gap-1">
      <div className="relative" style={{ width: size, height: size }}>
        <svg width={size} height={size} viewBox="0 0 76 76" role="img" aria-label={label}>
          <circle cx="38" cy="38" r={r} fill="none" stroke={macro.tint} strokeWidth="10" />
          <circle cx="38" cy="38" r={r} fill="none" stroke={macro.soft} strokeWidth="10" strokeDasharray={`${plan} ${c}`} transform="rotate(-90 38 38)" />
          <circle cx="38" cy="38" r={r} fill="none" stroke={macro.color} strokeWidth="10" strokeLinecap={eat > 0 ? "round" : "butt"} strokeDasharray={`${eat} ${c}`} transform="rotate(-90 38 38)" />
          {range && <circle cx="38" cy="38" r={outer} fill="none" stroke="var(--color-ink)" strokeWidth="2.5" strokeLinecap="round"
            strokeDasharray={`${Math.max(0.5, (zHi - zLo) * co)} ${co}`} strokeDashoffset={-zLo * co} transform="rotate(-90 38 38)" />}
        </svg>
        <div className="absolute inset-0 flex flex-col items-center justify-center">
          <span className="text-[16px] font-extrabold leading-none tnum">{line.eaten}</span>
          <span className="text-[10px] font-bold tnum" style={{ color: macro.color }}>+{Math.max(0, line.stillPlanned)}</span>
        </div>
      </div>
      <span className="text-[12px] font-extrabold" style={{ color: macro.color }}>{macro.name}</span>
      <StatusChip status={line.status} />
    </div>
  );
}

export function MacroRings({ summary, className, size }: { summary: Summary; className?: string; size?: number }) {
  const lines = [summary.protein, summary.fat, summary.carbs, summary.fiber];
  return (
    <div className={cn("grid grid-cols-4 gap-2", className)}>
      {MACROS.map((m, i) => <MacroRing key={m.key} macro={m} line={lines[i]} size={size} />)}
    </div>
  );
}

export function Legend({ items }: { items: { color: string; label: string; kind?: "dot" | "line" | "dash" | "hatch" }[] }) {
  return (
    <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[10px] font-bold text-muted">
      {items.map((it) => (
        <span key={it.label} className="flex items-center gap-1.5">
          {it.kind === "line" ? <span className="h-[3px] w-3 rounded-full" style={{ background: it.color }} />
            : it.kind === "dash" ? <span className="w-3 border-t-2 border-dashed" style={{ borderColor: it.color }} />
            : <span className="size-2 rounded-[3px]" style={{ background: it.color }} />}
          {it.label}
        </span>
      ))}
    </div>
  );
}

export function LinkRow({ onClick, children, sub, icon }: { onClick: () => void; children: React.ReactNode; sub?: React.ReactNode; icon?: React.ReactNode }) {
  return (
    <button onClick={onClick} className="flex w-full items-center gap-3 rounded-[16px] px-1 py-2.5 text-left hover:bg-bg">
      {icon && <span className="grid size-9 shrink-0 place-items-center rounded-[12px] bg-bg text-muted">{icon}</span>}
      <span className="min-w-0 flex-1">
        <span className="block text-[14px] font-bold">{children}</span>
        {sub && <span className="block truncate text-[12px] font-semibold text-muted">{sub}</span>}
      </span>
      <ChevronRight className="size-4 shrink-0 text-faint" />
    </button>
  );
}

export function Empty({ title, children, action }: { title: string; children?: React.ReactNode; action?: React.ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-2 rounded-[22px] border-[1.5px] border-dashed border-dashed px-6 py-10 text-center">
      <div className="text-[15px] font-extrabold">{title}</div>
      {children && <div className="max-w-sm text-[13px] font-semibold text-muted">{children}</div>}
      {action && <div className="mt-2">{action}</div>}
    </div>
  );
}

export function Stat({ label, value, sub, className }: { label: string; value: React.ReactNode; sub?: React.ReactNode; className?: string }) {
  return (
    <div className={cn("min-w-0", className)}>
      <div className="text-[11px] font-bold text-muted">{label}</div>
      <div className="text-[17px] font-extrabold tnum">{value}</div>
      {sub && <div className="text-[11px] font-semibold text-muted">{sub}</div>}
    </div>
  );
}

/** One nutrient of a day as a range bar (Plan day summary): value against its band, colour-coded when outside. */
export function RangeLine({ name, color, line, unit = "g" }: { name: string; color: string; line: Line; unit?: string }) {
  const r = line.range;
  const max = Math.max(r ? (r.max ?? r.min * 1.4) * 1.2 : 0, line.planned * 1.1, 1);
  const pct = (v: number) => `${Math.min(100, (v / max) * 100)}%`;
  return (
    <div className="flex flex-col gap-1.5">
      <div className="flex items-baseline justify-between gap-2">
        <span className="text-[12px] font-extrabold" style={{ color }}>{name}</span>
        <span className="text-[12px] font-semibold text-muted tnum">
          <span className={cn("font-extrabold", line.status.tone === "ok" || line.status.tone === "none" ? "text-ink" : toneText[line.status.tone])}>{line.planned}</span>
          {r ? ` / ${r.text} ${unit}` : ` ${unit}`}
        </span>
      </div>
      <div className="relative h-2 overflow-hidden rounded-full bg-track" aria-hidden>
        <div className="absolute inset-y-0 left-0 rounded-full" style={{ width: pct(line.planned), background: color, opacity: 0.85 }} />
        {r && <div className="hatch absolute inset-y-0" style={{ left: pct(r.min), width: r.max != null ? `calc(${pct(r.max)} - ${pct(r.min)})` : `calc(100% - ${pct(r.min)})` }} />}
      </div>
      <StatusChip status={line.status} className="self-start" />
    </div>
  );
}

export function Pill({ active, onClick, children, className }: { active?: boolean; onClick?: () => void; children: React.ReactNode; className?: string }) {
  return (
    <button
      onClick={onClick}
      className={cn(
        "inline-flex h-9 shrink-0 items-center gap-1.5 rounded-full border-[1.5px] px-3.5 text-[13px] font-bold transition-colors",
        active ? "border-ink bg-ink text-white" : "border-input bg-surface text-ink hover:bg-bg",
        className,
      )}
    >
      {children}
    </button>
  );
}
