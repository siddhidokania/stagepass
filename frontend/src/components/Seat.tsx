"use client";

import { memo } from "react";
import { motion } from "framer-motion";
import { Check, Loader2, Lock, X } from "lucide-react";
import type { SeatView } from "@/lib/types";
import { formatPrice, seatLabel, TIER_STYLES } from "@/lib/format";

export type SeatVisualState = "available" | "mine" | "pending" | "held" | "booked";

export function visualState(seat: SeatView, pending: boolean): SeatVisualState {
  if (pending) return "pending";
  if (seat.status === "BOOKED") return "booked";
  if (seat.status === "HELD") return seat.heldByYou ? "mine" : "held";
  return "available";
}

const BASE =
  "relative grid h-8 w-8 place-items-center rounded-lg text-[10px] font-semibold transition-colors sm:h-10 sm:w-10 sm:text-[11px]";

const STATE_CLASSES: Record<SeatVisualState, string> = {
  available:
    "border border-emerald-500/30 bg-ink-800 text-zinc-300 hover:border-emerald-400 hover:bg-emerald-500/10 hover:text-white cursor-pointer",
  mine: "border border-indigo-300/70 bg-gradient-to-br from-emerald-400 to-indigo-500 text-ink-950 shadow-glow-indigo cursor-pointer",
  pending: "border border-indigo-300/50 bg-indigo-500/20 text-indigo-100 cursor-wait",
  held: "border border-amber-400/50 bg-amber-500/10 text-amber-300 animate-pulse-amber cursor-not-allowed",
  booked: "border border-white/[0.04] bg-zinc-800/60 text-zinc-600 cursor-not-allowed",
};

interface SeatProps {
  seat: SeatView;
  pending: boolean;
  onToggle: (seat: SeatView) => void;
}

function SeatComponent({ seat, pending, onToggle }: SeatProps) {
  const state = visualState(seat, pending);
  const interactive = state === "available" || state === "mine";
  const tier = TIER_STYLES[seat.tier];
  const label = seatLabel(seat.rowLabel, seat.seatNumber);

  const statusText: Record<SeatVisualState, string> = {
    available: "available",
    mine: "selected by you",
    pending: "locking…",
    held: "held by another buyer",
    booked: "sold",
  };

  return (
    <motion.button
      type="button"
      layout={false}
      disabled={!interactive}
      onClick={() => interactive && onToggle(seat)}
      whileHover={interactive ? { scale: 1.14, y: -2 } : undefined}
      whileTap={interactive ? { scale: 0.9 } : undefined}
      animate={state === "mine" ? { scale: [1, 1.12, 1] } : { scale: 1 }}
      transition={{ type: "spring", stiffness: 500, damping: 22 }}
      className={`${BASE} ${STATE_CLASSES[state]}`}
      title={`${label} · ${tier.label} · ${formatPrice(seat.price)} — ${statusText[state]}`}
      aria-label={`Seat ${label}, ${tier.label}, ${formatPrice(seat.price)}, ${statusText[state]}`}
      aria-pressed={state === "mine"}
    >
      {state === "booked" && <X className="h-3.5 w-3.5 sm:h-4 sm:w-4" strokeWidth={2.5} />}
      {state === "held" && <Lock className="h-3 w-3 sm:h-3.5 sm:w-3.5" strokeWidth={2.5} />}
      {state === "pending" && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
      {state === "mine" && <Check className="h-3.5 w-3.5 sm:h-4 sm:w-4" strokeWidth={3} />}
      {state === "available" && (
        <>
          <span>{seat.seatNumber}</span>
          <span className={`absolute bottom-1 left-1/2 h-0.5 w-3 -translate-x-1/2 rounded-full ${tier.dot} opacity-70`} />
        </>
      )}
    </motion.button>
  );
}

export const Seat = memo(SeatComponent);
