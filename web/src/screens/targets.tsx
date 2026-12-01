import { useQuery } from "@/lib/store";
import { fmt1 } from "@/lib/format";
import { saveSettings } from "@/lib/settings";
import type { SettingsView } from "@/lib/types";
import { Card, Page, Pill, ScreenHeader, SectionTitle } from "@/components/fuel";
import { NumberField } from "@/components/number-field";
import type { Energy } from "@/lib/types";

/* Macro & fiber targets (PRD §7.14, Targets.dc.html). Protein and fat in g/kg of reference weight; carbs fill the rest. */

function RangeCard({ name, color, min, max, refKg, onMin, onMax }: { name: string; color: string; min: number; max: number; refKg: number | null; onMin: (v: number) => void; onMax: (v: number) => void }) {
  return (
    <Card className="flex flex-col gap-2">
      <h2 className="text-[15px] font-extrabold" style={{ color }}>{name}</h2>
      <div className="flex flex-wrap items-center gap-2 text-[13px] font-semibold text-muted">
        Min <NumberField value={min} onCommit={(v) => v != null && onMin(v)} min={0.1} max={5} label={`${name} minimum g per kg`} />
        Max <NumberField value={max} onCommit={(v) => v != null && onMax(v)} min={0.1} max={5} label={`${name} maximum g per kg`} />
        g/kg
      </div>
      <p className="text-[12px] font-semibold">{refKg != null ? `= ${Math.round(min * refKg)}–${Math.round(max * refKg)} g/day at ${fmt1(refKg)} kg` : "g/day appear after the first weigh-in"}</p>
    </Card>
  );
}

export function TargetsScreen() {
  const v = useQuery<SettingsView>("settings");
  const e = useQuery<Energy>("energy");
  const s = v.settings;
  return (
    <Page>
      <ScreenHeader title="Macro & fiber targets" subtitle="Order: protein · fat · carbs · fiber" />
      <Card>
        <SectionTitle>Reference weight</SectionTitle>
        <div className="flex flex-wrap gap-1.5">
          {[7, 14, 28].map((w) => {
            const r = v.referenceByWindow[String(w)];
            return <Pill key={w} active={s.referenceWindowDays === w} onClick={() => saveSettings({ referenceWindowDays: w })}>{w} days{r != null ? ` · ${fmt1(r)} kg` : ""}</Pill>;
          })}
        </div>
        <p className="mt-2 text-[12px] font-semibold text-muted">Average trend weight over the window, recomputed once a day.</p>
      </Card>
      <div className="grid gap-4 sm:grid-cols-2">
        <RangeCard name="Protein" color="var(--color-protein)" min={s.proteinMinGPerKg} max={s.proteinMaxGPerKg} refKg={v.referenceKg}
          onMin={(x) => saveSettings({ proteinMinGPerKg: x })} onMax={(x) => saveSettings({ proteinMaxGPerKg: x })} />
        <RangeCard name="Fat" color="var(--color-fat)" min={s.fatMinGPerKg} max={s.fatMaxGPerKg} refKg={v.referenceKg}
          onMin={(x) => saveSettings({ fatMinGPerKg: x })} onMax={(x) => saveSettings({ fatMaxGPerKg: x })} />
      </div>
      <Card className="flex flex-col gap-2">
        <div className="flex items-center gap-2">
          <h2 className="flex-1 text-[15px] font-extrabold text-fiber">Fiber minimum</h2>
          <NumberField value={s.fiberMinG} digits={0} min={5} max={100} label="Fiber minimum grams per day" onCommit={(x) => x != null && saveSettings({ fiberMinG: Math.round(x) })} />
          <span className="text-[13px] font-semibold text-muted">g/day</span>
        </div>
        <p className="text-[12px] font-semibold text-muted">Default 30 g (DGE).</p>
      </Card>
      <p className="rounded-[14px] bg-carbs-tint px-3.5 py-3 text-[13px] font-semibold">
        <b>Carbs have no target of their own</b> — they fill the rest of the calorie zone.
        {e.indicativeCarbs && ` Today that is roughly ${e.indicativeCarbs.text} g, depending on the protein and fat you plan.`}
      </p>
    </Page>
  );
}
