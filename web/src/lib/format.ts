// Number and date wording shared by all screens (same as the phone: "2,510", "Thursday, 26 November").

export const fmt = (n: number | null | undefined): string =>
  n == null || Number.isNaN(n) ? "—" : Math.round(n).toLocaleString("en-US");

export const fmt1 = (n: number | null | undefined): string => (n == null || Number.isNaN(n) ? "—" : n.toFixed(1));

export const signed = (n: number, digits = 0): string => {
  const v = digits === 0 ? Math.round(n) : Number(n.toFixed(digits));
  const s = digits === 0 ? Math.abs(v).toLocaleString("en-US") : Math.abs(v).toFixed(digits);
  return (v > 0 ? "+" : v < 0 ? "−" : "±") + s;
};

export function isoDate(d: Date): string {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${y}-${m}-${day}`;
}

export function parseIso(s: string): Date {
  const [y, m, d] = s.split("-").map(Number);
  return new Date(y, m - 1, d);
}

export function addDays(iso: string, n: number): string {
  const d = parseIso(iso);
  d.setDate(d.getDate() + n);
  return isoDate(d);
}

export function daysBetween(a: string, b: string): number {
  return Math.round((parseIso(b).getTime() - parseIso(a).getTime()) / 86_400_000);
}

export function mondayOf(iso: string): string {
  const d = parseIso(iso);
  const dow = (d.getDay() + 6) % 7;
  d.setDate(d.getDate() - dow);
  return isoDate(d);
}

const opts = (o: Intl.DateTimeFormatOptions) => new Intl.DateTimeFormat("en-GB", o);
const longFmt = opts({ weekday: "long", day: "numeric", month: "long" });
const shortFmt = opts({ day: "numeric", month: "short" });
const dowFmt = opts({ weekday: "short" });
const monthFmt = opts({ month: "long", year: "numeric" });

export const longDate = (iso: string) => longFmt.format(parseIso(iso));
export const shortDate = (iso: string) => shortFmt.format(parseIso(iso));
export const weekday = (iso: string) => dowFmt.format(parseIso(iso));
export const monthName = (iso: string) => monthFmt.format(parseIso(iso));
export const dayNum = (iso: string) => parseIso(iso).getDate();

export function relativeDay(iso: string, today: string): string {
  const d = daysBetween(today, iso);
  if (d === 0) return "Today";
  if (d === 1) return "Tomorrow";
  if (d === -1) return "Yesterday";
  return longDate(iso);
}

export function timeAgo(ms: number): string {
  const s = Math.round((Date.now() - ms) / 1000);
  if (s < 60) return "just now";
  if (s < 3600) return `${Math.round(s / 60)} min ago`;
  if (s < 86400) return `${Math.round(s / 3600)} h ago`;
  return `${Math.round(s / 86400)} days ago`;
}
