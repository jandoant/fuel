import * as React from "react";
import { daysBetween, shortDate } from "@/lib/format";

/* Small SVG charts drawn to the container's width (phone: app/ui/components/TimeChart.kt). */

export function useWidth<T extends HTMLElement>(): [React.RefObject<T | null>, number] {
  const ref = React.useRef<T>(null);
  const [w, setW] = React.useState(0);
  React.useLayoutEffect(() => {
    const el = ref.current;
    if (!el) return;
    const ro = new ResizeObserver(([e]) => setW(Math.round(e.contentRect.width)));
    ro.observe(el);
    setW(Math.round(el.getBoundingClientRect().width));
    return () => ro.disconnect();
  }, []);
  return [ref, w];
}

export interface Axis { min: number; max: number; ticks?: number[]; format?: (v: number) => string }
type Side = "left" | "right";
export type Series =
  | { kind: "bars"; points: [string, number | null][]; days: number; color: string; dashedOutline?: boolean }
  | { kind: "line"; points: [string, number][]; color: string; width?: number; dashed?: boolean; stepped?: boolean; side?: Side }
  | { kind: "dots"; points: [string, number][]; color: string; r?: number; side?: Side }
  | { kind: "band"; points: [string, number, number][]; color: string; side?: Side }
  | { kind: "hline"; value: number; color: string; dashed?: boolean; side?: Side };

export function axisAround(values: number[], pad: number, format?: (v: number) => string): Axis {
  if (!values.length) return { min: 0, max: 1, ticks: [], format };
  const lo = Math.min(...values) - pad, hi = Math.max(...values) + pad;
  // Round the two gridlines to a readable step (2,850 rather than 2,862; 82.5 rather than 82.47).
  const step = 10 ** Math.floor(Math.log10(Math.max((hi - lo) / 4, 1e-6)));
  const round = (v: number) => Math.round(v / step) * step;
  return { min: lo, max: hi, ticks: [round(lo + (hi - lo) * 0.2), round(lo + (hi - lo) * 0.8)], format };
}

export function TimeChart({
  from, to, height = 170, left, right, series, label, startLabel = true, endLabel = "Today",
}: { from: string; to: string; height?: number; left: Axis; right?: Axis | null; series: Series[]; label: string; startLabel?: boolean; endLabel?: string }) {
  const [ref, width] = useWidth<HTMLDivElement>();
  const padL = 36, padR = right ? 36 : 8, padT = 8, padB = 20;
  const w = Math.max(0, width - padL - padR), h = height - padT - padB;
  const span = Math.max(1, daysBetween(from, to) + 1);
  const x = (d: string) => padL + (daysBetween(from, d) / span) * w;
  const dayW = w / span;
  const y = (v: number, side: Side = "left") => {
    const a = side === "right" && right ? right : left;
    return padT + h - ((v - a.min) / (a.max - a.min || 1)) * h;
  };
  const path = (pts: [string, number][], side?: Side, stepped?: boolean) =>
    pts.map(([d, v], i) => {
      const px = x(d) + dayW / 2, py = y(v, side);
      if (i === 0) return `M${px},${py}`;
      return stepped ? `H${px}V${py}` : `L${px},${py}`;
    }).join("");
  const fmtL = left.format ?? ((v: number) => Math.round(v).toLocaleString("en-US"));
  const fmtR = right?.format ?? ((v: number) => v.toFixed(1));
  return (
    <div ref={ref} className="w-full">
      {width > 0 && (
        <svg width={width} height={height} role="img" aria-label={label} className="block overflow-visible">
          {(left.ticks ?? []).map((t) => (
            <g key={`l${t}`}>
              <line x1={padL} x2={padL + w} y1={y(t)} y2={y(t)} stroke="var(--color-line)" strokeWidth={1} />
              <text x={padL - 6} y={y(t) + 3} textAnchor="end" fontSize={10} fontWeight={700} fill="var(--color-subtle)">{fmtL(t)}</text>
            </g>
          ))}
          {right && (right.ticks ?? []).map((t) => (
            <text key={`r${t}`} x={padL + w + 6} y={y(t, "right") + 3} fontSize={10} fontWeight={700} fill="var(--color-subtle)">{fmtR(t)}</text>
          ))}
          {series.map((s, i) => {
            switch (s.kind) {
              case "bars":
                return <g key={i}>{s.points.map(([d, v]) => v == null ? null : (
                  <rect key={d} x={x(d) + Math.max(1, dayW * s.days * 0.12)} width={Math.max(2, dayW * s.days * 0.76)} y={y(v)} height={Math.max(0, padT + h - y(v))}
                    rx={Math.min(4, dayW * s.days * 0.3)} fill={s.color} />
                ))}</g>;
              case "line":
                return s.points.length ? <path key={i} d={path(s.points, s.side, s.stepped)} fill="none" stroke={s.color} strokeWidth={s.width ?? 2}
                  strokeDasharray={s.dashed ? "5 4" : undefined} strokeLinejoin="round" strokeLinecap="round" /> : null;
              case "dots":
                return <g key={i}>{s.points.map(([d, v]) => <circle key={d} cx={x(d) + dayW / 2} cy={y(v, s.side)} r={s.r ?? 2} fill={s.color} />)}</g>;
              case "band": {
                if (!s.points.length) return null;
                const top = s.points.map(([d, , hi], j) => `${j ? "L" : "M"}${x(d) + dayW / 2},${y(hi, s.side)}`).join("");
                const bottom = [...s.points].reverse().map(([d, lo]) => `L${x(d) + dayW / 2},${y(lo, s.side)}`).join("");
                return <path key={i} d={`${top}${bottom}Z`} fill={s.color} />;
              }
              case "hline":
                return <line key={i} x1={padL} x2={padL + w} y1={y(s.value, s.side)} y2={y(s.value, s.side)} stroke={s.color} strokeWidth={1.5} strokeDasharray={s.dashed ? "5 4" : undefined} />;
            }
          })}
          {startLabel && <text x={padL} y={height - 4} fontSize={10} fontWeight={700} fill="var(--color-subtle)">{shortDate(from)}</text>}
          <text x={padL + w} y={height - 4} textAnchor="end" fontSize={10} fontWeight={700} fill="var(--color-subtle)">{endLabel}</text>
        </svg>
      )}
    </div>
  );
}

/** Horizontal scale with a marker and a likely range (Body "Balance from weight", −600…+600). */
export function RangeScale({ value, low, high, min, max, labels }: { value: number; low: number; high: number; min: number; max: number; labels: [string, string, string] }) {
  const pct = (v: number) => `${((Math.max(min, Math.min(max, v)) - min) / (max - min)) * 100}%`;
  return (
    <div aria-hidden className="flex flex-col gap-1.5">
      <div className="relative h-3 rounded-full bg-gradient-to-r from-protein-tint via-line-2 to-fat-tint">
        <div className="absolute inset-y-0 rounded-full bg-ink/15" style={{ left: pct(low), width: `calc(${pct(high)} - ${pct(low)})` }} />
        <div className="absolute top-1/2 h-1/2 w-px -translate-y-1/2 bg-subtle" style={{ left: "50%" }} />
        <div className="absolute top-1/2 size-4 -translate-x-1/2 -translate-y-1/2 rounded-full border-[3px] border-white bg-ink shadow-soft" style={{ left: pct(value) }} />
      </div>
      <div className="flex justify-between text-[10px] font-bold text-subtle"><span>{labels[0]}</span><span>{labels[1]}</span><span>{labels[2]}</span></div>
    </div>
  );
}

/** "4 weeks · 6 months · All time" (0, 1, 2 — the engine's range argument). */
export function RangeTabs({ value, onChange }: { value: number; onChange: (v: number) => void }) {
  const items = ["4 weeks", "6 months", "All time"];
  return (
    <div role="tablist" className="inline-flex w-full max-w-[360px] items-center rounded-full bg-track/70 p-1">
      {items.map((t, i) => (
        <button key={t} role="tab" aria-selected={value === i} onClick={() => onChange(i)}
          className={"inline-flex h-8 flex-1 items-center justify-center rounded-full px-3 text-[13px] font-bold transition-colors " + (value === i ? "bg-surface text-ink shadow-soft" : "text-muted")}>
          {t}
        </button>
      ))}
    </div>
  );
}
