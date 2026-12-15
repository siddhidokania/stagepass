"use client";

import { useMemo } from "react";
import type { SeatTier, SeatView } from "@/lib/types";
import { formatPrice, TIER_STYLES } from "@/lib/format";
import { Seat } from "./Seat";
import { Stage } from "./Stage";

interface SeatMapProps {
  seats: SeatView[];
  pendingIds: Set<string>;
  onToggle: (seat: SeatView) => void;
}

export function SeatMap({ seats, pendingIds, onToggle }: SeatMapProps) {
  const rows = useMemo(() => {
    const byRow = new Map<string, SeatView[]>();
    seats.forEach((seat) => {
      const list = byRow.get(seat.rowLabel) ?? [];
      list.push(seat);
      byRow.set(seat.rowLabel, list);
    });
    return Array.from(byRow.entries())
      .sort(([a], [b]) => a.localeCompare(b))
      .map(([row, list]) => ({ row, seats: list.sort((a, b) => a.seatNumber - b.seatNumber) }));
  }, [seats]);

  const tierPrices = useMemo(() => {
    const prices = new Map<SeatTier, number>();
    seats.forEach((s) => prices.set(s.tier, s.price));
    return prices;
  }, [seats]);

  return (
    <div className="glass overflow-hidden p-4 sm:p-8">
      <Stage />

      <div className="mt-8 overflow-x-auto pb-2">
        <div className="mx-auto flex w-max flex-col gap-2.5 sm:gap-3">
          {rows.map(({ row, seats: rowSeats }) => {
            const half = Math.ceil(rowSeats.length / 2);
            const tier = rowSeats[0]?.tier;
            return (
              <div key={row} className="flex items-center gap-2 sm:gap-3">
                <span className={`w-5 text-center font-mono text-xs font-bold ${tier ? TIER_STYLES[tier].text : ""}`}>
                  {row}
                </span>
                <div className="flex gap-1.5 sm:gap-2">
                  {rowSeats.slice(0, half).map((seat) => (
                    <Seat key={seat.id} seat={seat} pending={pendingIds.has(seat.id)} onToggle={onToggle} />
                  ))}
                </div>
                <div className="w-4 sm:w-8" aria-hidden />
                <div className="flex gap-1.5 sm:gap-2">
                  {rowSeats.slice(half).map((seat) => (
                    <Seat key={seat.id} seat={seat} pending={pendingIds.has(seat.id)} onToggle={onToggle} />
                  ))}
                </div>
                <span className={`w-5 text-center font-mono text-xs font-bold ${tier ? TIER_STYLES[tier].text : ""}`}>
                  {row}
                </span>
              </div>
            );
          })}
        </div>
      </div>

      <div className="mt-8 flex flex-col gap-4 border-t border-white/[0.06] pt-5 lg:flex-row lg:items-center lg:justify-between">
        <div className="flex flex-wrap gap-x-5 gap-y-2 text-xs text-zinc-400">
          <Legend className="border border-emerald-500/40 bg-ink-800" label="Available" />
          <Legend className="bg-gradient-to-br from-emerald-400 to-indigo-500 shadow-glow-indigo" label="Selected by you" />
          <Legend className="border border-amber-400/60 bg-amber-500/15 animate-pulse-amber" label="Held by another buyer" />
          <Legend className="bg-zinc-800" label="Sold" />
        </div>
        <div className="flex flex-wrap gap-2">
          {(["VIP", "GOLD", "SILVER"] as SeatTier[]).map((t) =>
            tierPrices.has(t) ? (
              <span
                key={t}
                className="inline-flex items-center gap-2 rounded-full border border-white/[0.07] bg-white/[0.02] px-3 py-1 text-xs"
              >
                <span className={`h-2 w-2 rounded-full ${TIER_STYLES[t].dot}`} />
                <span className={TIER_STYLES[t].text}>{TIER_STYLES[t].label}</span>
                <span className="text-zinc-400">{formatPrice(tierPrices.get(t)!)}</span>
              </span>
            ) : null,
          )}
        </div>
      </div>
    </div>
  );
}

function Legend({ className, label }: { className: string; label: string }) {
  return (
    <span className="inline-flex items-center gap-2">
      <span className={`h-3.5 w-3.5 rounded ${className}`} />
      {label}
    </span>
  );
}
