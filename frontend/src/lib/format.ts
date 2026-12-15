import type { SeatTier } from "./types";

const inr = new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR", maximumFractionDigits: 0 });

export const formatPrice = (amount: number) => inr.format(amount);

export function formatEventDate(iso: string): string {
  return new Intl.DateTimeFormat("en-IN", {
    weekday: "short",
    day: "numeric",
    month: "short",
    year: "numeric",
    hour: "numeric",
    minute: "2-digit",
    timeZone: "Asia/Kolkata",
  }).format(new Date(iso));
}

export function formatShortDate(iso: string): { day: string; month: string } {
  const d = new Date(iso);
  return {
    day: new Intl.DateTimeFormat("en-IN", { day: "2-digit", timeZone: "Asia/Kolkata" }).format(d),
    month: new Intl.DateTimeFormat("en-IN", { month: "short", timeZone: "Asia/Kolkata" }).format(d).toUpperCase(),
  };
}

export function formatCountdown(ms: number): string {
  const total = Math.max(0, Math.ceil(ms / 1000));
  const m = Math.floor(total / 60);
  const s = total % 60;
  return `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
}

export const seatLabel = (row: string, n: number) => `${row}${n}`;

export const TIER_STYLES: Record<SeatTier, { label: string; text: string; dot: string; ring: string }> = {
  VIP: { label: "VIP", text: "text-violet-300", dot: "bg-violet-400", ring: "ring-violet-400/40" },
  GOLD: { label: "Gold", text: "text-amber-300", dot: "bg-amber-400", ring: "ring-amber-400/40" },
  SILVER: { label: "Silver", text: "text-sky-300", dot: "bg-sky-400", ring: "ring-sky-400/40" },
};
