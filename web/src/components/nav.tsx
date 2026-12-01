import {
  Activity, BookOpen, CalendarDays, CalendarRange, ClipboardCheck, Cloud, CloudOff, Flame, Home, LineChart, Scale,
  Settings, Target, UtensilsCrossed,
} from "lucide-react";
import { cn } from "@/lib/utils";
import { href, useRoute } from "@/lib/router";
import { useQuery, useStore } from "@/lib/store";
import { fmt, fmt1, timeAgo } from "@/lib/format";
import type { Energy } from "@/lib/types";

const MAIN = [
  { to: "/", label: "Today", icon: Home, match: [""] },
  { to: "/plan", label: "Meal plan", icon: CalendarRange, match: ["plan"] },
  { to: "/calendar", label: "Calendar", icon: CalendarDays, match: ["calendar"] },
  { to: "/body", label: "Body", icon: Scale, match: ["body"] },
  { to: "/energy", label: "Energy", icon: Flame, match: ["energy", "starting"] },
  { to: "/trends", label: "Trends", icon: LineChart, match: ["trends"] },
  { to: "/checkin", label: "Check-in", icon: ClipboardCheck, match: ["checkin"] },
];
const SECONDARY = [
  { to: "/recipes", label: "Recipes", icon: BookOpen, match: ["recipes"] },
  { to: "/foods", label: "My foods", icon: UtensilsCrossed, match: ["foods"] },
  { to: "/targets", label: "Macro & fiber targets", icon: Target, match: ["targets"] },
  { to: "/settings", label: "Settings", icon: Settings, match: ["settings"] },
  { to: "/data", label: "Sync & data", icon: Activity, match: ["data"] },
];

export function NavContent({ onNavigate }: { onNavigate?: () => void }) {
  const route = useRoute();
  const first = route.parts[0] ?? "";
  const ready = useStore((s) => s.ready);
  const item = (it: (typeof MAIN)[number]) => {
    const active = it.match.includes(first);
    const Icon = it.icon;
    return (
      <a key={it.to} href={href(it.to)} onClick={onNavigate} aria-current={active ? "page" : undefined}
        className={cn("flex min-h-12 items-center gap-3.5 rounded-full px-3.5 text-[14px] transition-colors",
          active ? "bg-accent-bg font-extrabold text-accent-text" : "font-semibold text-ink hover:bg-line-2")}>
        <Icon className="size-5" strokeWidth={2} aria-hidden />{it.label}
      </a>
    );
  };
  return (
    <nav aria-label="Main navigation" className="flex h-full flex-col gap-1 px-3 pb-4 pt-5">
      <div className="flex items-center gap-3 px-3 pb-4">
        <img src="/icon-512.png" alt="" className="size-10 rounded-[12px] shadow-soft" />
        <div className="min-w-0">
          <div className="text-[18px] font-extrabold leading-tight">Fuel</div>
          {ready && <NavSummary />}
        </div>
      </div>
      {MAIN.map(item)}
      <div className="mx-3.5 my-2.5 h-px bg-line" />
      {SECONDARY.map(item)}
      <div className="flex-1" />
      <SyncStatus />
    </nav>
  );
}

function NavSummary() {
  const e = useQuery<Energy>("energy");
  return (
    <div className="truncate text-[12px] font-semibold text-muted">
      {e.trendKg != null ? `Trend ${fmt1(e.trendKg)} kg` : "No weigh-ins yet"}
      {e.zone ? ` · target ${fmt(e.zone.target)} kcal` : ""}
    </div>
  );
}

export function SyncStatus({ className }: { className?: string }) {
  const s = useStore((st) => st);
  const ok = s.connection === "online";
  const text = {
    loading: "Connecting…",
    online: s.pendingCount ? `Saving ${s.pendingCount} changes…` : `Synced ${s.lastSyncAt ? timeAgo(s.lastSyncAt) : ""}`,
    offline: s.pendingCount ? `Offline · ${s.pendingCount} changes waiting` : "Offline",
    keyRejected: "Sync key rejected",
    noKey: "No sync key yet",
  }[s.connection];
  return (
    <a href={href("/data")} className={cn("flex items-center gap-2 px-3.5 text-[12px] font-semibold text-muted", className)}>
      {ok ? <Cloud className="size-4 text-accent" /> : <CloudOff className={cn("size-4", s.connection === "loading" ? "text-subtle" : "text-warn")} />}
      <span className="truncate">{text}</span>
    </a>
  );
}

