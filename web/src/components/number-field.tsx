import * as React from "react";
import { cn } from "@/lib/utils";
import { Input } from "./ui/input";

/** A number box that commits on blur or Enter; invalid input snaps back to the stored value. */
export function NumberField({ value, onCommit, label, min, max, allowEmpty, className, digits = 2 }: {
  value: number | null; onCommit: (v: number | null) => void; label: string; min?: number; max?: number; allowEmpty?: boolean; className?: string; digits?: number;
}) {
  const shown = value == null ? "" : String(Math.round(value * 10 ** digits) / 10 ** digits);
  const [text, setText] = React.useState<string | null>(null);
  const commit = () => {
    if (text == null) return;
    const t = text.trim();
    setText(null);
    if (t === "") { if (allowEmpty) onCommit(null); return; }
    const v = Number(t.replace(",", "."));
    if (!Number.isFinite(v) || (min != null && v < min) || (max != null && v > max)) return;
    if (v !== value) onCommit(v);
  };
  return (
    <Input inputMode="decimal" aria-label={label} value={text ?? shown} className={cn("h-9 w-20 text-right font-bold tnum", className)}
      onChange={(e) => setText(e.target.value)} onBlur={commit} onKeyDown={(e) => { if (e.key === "Enter") (e.target as HTMLInputElement).blur(); }} />
  );
}
