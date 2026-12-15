"use client";

import { AnimatePresence, motion } from "framer-motion";
import { ArrowRight, Timer, Trash2 } from "lucide-react";
import type { SeatView } from "@/lib/types";
import { formatCountdown, formatPrice, seatLabel, TIER_STYLES } from "@/lib/format";
import { useCountdown } from "@/hooks/useCountdown";

interface CheckoutBarProps {
  seats: SeatView[];
  clockOffsetMs: number;
  onCheckout: () => void;
  onClear: () => void;
}

export function CheckoutBar({ seats, clockOffsetMs, onCheckout, onClear }: CheckoutBarProps) {
  const earliestExpiry = seats
    .map((s) => s.expiresAt)
    .filter((x): x is string => Boolean(x))
    .sort()[0];
  const remaining = useCountdown(earliestExpiry, clockOffsetMs);
  const total = seats.reduce((sum, s) => sum + s.price, 0);
  const urgent = remaining !== null && remaining < 60_000;

  return (
    <AnimatePresence>
      {seats.length > 0 && (
        <motion.div
          initial={{ y: 120, opacity: 0 }}
          animate={{ y: 0, opacity: 1 }}
          exit={{ y: 120, opacity: 0 }}
          transition={{ type: "spring", stiffness: 260, damping: 28 }}
          className="no-print fixed inset-x-0 bottom-0 z-40 px-3 pb-3 sm:px-6 sm:pb-6"
        >
          <div className="glass-strong mx-auto flex max-w-5xl flex-col gap-4 border-emerald-400/15 p-4 sm:flex-row sm:items-center sm:justify-between sm:p-5">
            <div className="min-w-0 flex-1">
              <div className="flex items-center gap-2">
                <p className="label-caps">Your seats ({seats.length})</p>
                <button
                  onClick={onClear}
                  className="inline-flex items-center gap-1 rounded-md px-1.5 py-0.5 text-[11px] text-zinc-500 transition hover:bg-white/5 hover:text-rose-300"
                >
                  <Trash2 className="h-3 w-3" /> Release all
                </button>
              </div>
              <div className="mt-2 flex flex-wrap gap-1.5">
                <AnimatePresence initial={false}>
                  {seats.map((seat) => (
                    <motion.span
                      key={seat.id}
                      initial={{ scale: 0.6, opacity: 0 }}
                      animate={{ scale: 1, opacity: 1 }}
                      exit={{ scale: 0.6, opacity: 0 }}
                      className="inline-flex items-center gap-1.5 rounded-lg border border-indigo-300/30 bg-indigo-500/10 px-2 py-1 font-mono text-xs font-semibold text-indigo-100"
                    >
                      <span className={`h-1.5 w-1.5 rounded-full ${TIER_STYLES[seat.tier].dot}`} />
                      {seatLabel(seat.rowLabel, seat.seatNumber)}
                    </motion.span>
                  ))}
                </AnimatePresence>
              </div>
            </div>

            <div className="flex items-center justify-between gap-4 sm:justify-end sm:gap-6">
              <div
                className={`flex items-center gap-2 rounded-xl border px-3 py-2 font-mono text-lg font-semibold tabular-nums transition-colors ${
                  urgent
                    ? "border-rose-400/40 bg-rose-500/10 text-rose-300"
                    : "border-amber-400/25 bg-amber-400/[0.07] text-amber-200"
                }`}
                aria-live="polite"
                title="Your seats are held until this timer runs out"
              >
                <Timer className={`h-4 w-4 ${urgent ? "animate-pulse" : ""}`} />
                {remaining === null ? "--:--" : formatCountdown(remaining)}
              </div>
              <div className="text-right">
                <p className="label-caps">Total</p>
                <p className="text-xl font-semibold text-white">{formatPrice(total)}</p>
              </div>
              <button onClick={onCheckout} className="btn-primary whitespace-nowrap">
                Proceed to Checkout <ArrowRight className="h-4 w-4" />
              </button>
            </div>
          </div>
        </motion.div>
      )}
    </AnimatePresence>
  );
}
