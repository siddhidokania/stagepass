"use client";

import { useEffect, useRef, useState } from "react";
import { AnimatePresence, motion } from "framer-motion";
import { CreditCard, KeyRound, Loader2, Lock, Mail, User, X } from "lucide-react";
import { api, ApiError, errorMessage } from "@/lib/api";
import type { BookingResponse, EventSummary, SeatView } from "@/lib/types";
import { formatCountdown, formatPrice, seatLabel, TIER_STYLES } from "@/lib/format";
import { uuidv4 } from "@/lib/uuid";
import { useCountdown } from "@/hooks/useCountdown";
import { useAuth } from "./AuthProvider";
import { AuthForm, type AuthMode } from "./AuthForm";

interface CheckoutModalProps {
  open: boolean;
  event: EventSummary;
  seats: SeatView[];
  sessionId: string;
  clockOffsetMs: number;
  onClose: () => void;
  onBooked: (booking: BookingResponse, replayed: boolean) => void;
  onHoldLost: (message: string) => void;
}

export function CheckoutModal({
  open,
  event,
  seats,
  sessionId,
  clockOffsetMs,
  onClose,
  onBooked,
  onHoldLost,
}: CheckoutModalProps) {
  const { status, user } = useAuth();
  const [authMode, setAuthMode] = useState<AuthMode>("login");
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  /**
   * One Idempotency-Key per checkout attempt. It is created when the modal opens and reused for every retry
   * of the same payment, so a network blip or double-click can never produce two bookings.
   */
  const idempotencyKey = useRef<string>("");
  const payButton = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (open) {
      idempotencyKey.current = uuidv4();
      setError(null);
      setTimeout(() => payButton.current?.focus(), 50);
    }
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && !submitting && onClose();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [open, submitting, onClose]);

  const earliestExpiry = seats.map((s) => s.expiresAt).filter((x): x is string => Boolean(x)).sort()[0];
  const remaining = useCountdown(open ? earliestExpiry : null, clockOffsetMs);
  const total = seats.reduce((sum, s) => sum + s.price, 0);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (status !== "authenticated" || seats.length === 0) return;
    setSubmitting(true);
    setError(null);
    try {
      const { booking, replayed } = await api.confirmBooking(
        {
          eventId: event.id,
          seatIds: seats.map((s) => s.id),
          sessionId,
        },
        idempotencyKey.current,
      );
      onBooked(booking, replayed);
    } catch (err) {
      const apiErr = err instanceof ApiError ? err : null;
      if (apiErr?.status === 401) {
        setError("Your sign-in expired. Please sign in again; your seats are still held.");
      } else if (apiErr?.status === 409) {
        onHoldLost(apiErr.message);
      } else if (apiErr?.isNetworkError) {
        setError("Network error. Your seats are still held — retrying is safe, it uses the same Idempotency-Key.");
      } else {
        setError(errorMessage(err, "Booking failed. Please try again."));
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <AnimatePresence>
      {open && (
        <motion.div
          className="no-print fixed inset-0 z-50 flex items-end justify-center bg-black/70 p-0 backdrop-blur-sm sm:items-center sm:p-6"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          onClick={() => !submitting && onClose()}
        >
          <motion.div
            role="dialog"
            aria-modal="true"
            aria-labelledby="checkout-title"
            initial={{ y: 60, opacity: 0, scale: 0.98 }}
            animate={{ y: 0, opacity: 1, scale: 1 }}
            exit={{ y: 60, opacity: 0, scale: 0.98 }}
            transition={{ type: "spring", stiffness: 320, damping: 30 }}
            onClick={(e) => e.stopPropagation()}
            className="glass-strong w-full max-w-lg overflow-hidden rounded-b-none sm:rounded-2xl"
          >
            <div className="relative h-20" style={{ background: event.bannerGradient }}>
              <div className="absolute inset-0 bg-gradient-to-t from-ink-900 to-transparent" />
              <button
                onClick={onClose}
                disabled={submitting}
                className="absolute right-3 top-3 rounded-lg bg-black/30 p-1.5 text-white/80 backdrop-blur transition hover:bg-black/50 hover:text-white"
                aria-label="Close checkout"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <div className="-mt-8 space-y-5 p-5 sm:p-6">
              <div className="relative">
                <p className="label-caps">Checkout</p>
                <h2 id="checkout-title" className="mt-1 text-xl font-semibold tracking-tight text-white">
                  {event.title}
                </h2>
              </div>

              <div className="rounded-xl border border-white/[0.07] bg-white/[0.02] p-3">
                <div className="flex flex-wrap gap-1.5">
                  {seats.map((s) => (
                    <span
                      key={s.id}
                      className="inline-flex items-center gap-1.5 rounded-md bg-white/[0.05] px-2 py-1 font-mono text-xs text-zinc-200"
                    >
                      <span className={`h-1.5 w-1.5 rounded-full ${TIER_STYLES[s.tier].dot}`} />
                      {seatLabel(s.rowLabel, s.seatNumber)} · {formatPrice(s.price)}
                    </span>
                  ))}
                </div>
                <div className="mt-3 flex items-center justify-between border-t border-white/[0.06] pt-3 text-sm">
                  <span className="flex items-center gap-1.5 text-amber-200">
                    <Lock className="h-3.5 w-3.5" /> Held for{" "}
                    <span className="font-mono tabular-nums">{remaining === null ? "--:--" : formatCountdown(remaining)}</span>
                  </span>
                  <span className="text-lg font-semibold text-white">{formatPrice(total)}</span>
                </div>
              </div>

              {status !== "authenticated" || !user ? (
                <div className="space-y-3">
                  <p className="text-sm text-zinc-300">
                    Sign in or create an account to finish booking. Your seats stay held while you do.
                  </p>
                  {status === "loading" ? (
                    <div className="grid h-24 place-items-center text-zinc-500">
                      <Loader2 className="h-5 w-5 animate-spin" />
                    </div>
                  ) : (
                    <AuthForm compact mode={authMode} onModeChange={setAuthMode} onSuccess={() => setError(null)} />
                  )}
                </div>
              ) : (
              <form onSubmit={submit} className="space-y-5" noValidate>
                <div className="flex items-center gap-3 rounded-xl border border-white/[0.07] bg-white/[0.02] p-3">
                  <span className="grid h-9 w-9 place-items-center rounded-lg bg-white/[0.06] text-zinc-300">
                    <User className="h-4 w-4" />
                  </span>
                  <div className="min-w-0 flex-1">
                    <p className="truncate text-sm font-medium text-white">{user.fullName}</p>
                    <p className="flex items-center gap-1 truncate text-xs text-zinc-500">
                      <Mail className="h-3 w-3" /> E-ticket goes to {user.email}
                    </p>
                  </div>
                </div>

              {error && (
                <div className="rounded-xl border border-rose-400/25 bg-rose-500/10 px-3 py-2.5 text-sm text-rose-200">{error}</div>
              )}

              <button ref={payButton} type="submit" className="btn-primary w-full py-3 text-base" disabled={submitting}>
                {submitting ? <Loader2 className="h-5 w-5 animate-spin" /> : <CreditCard className="h-5 w-5" />}
                {submitting ? "Confirming…" : `Pay ${formatPrice(total)} & Confirm`}
              </button>
              <p className="flex items-center justify-center gap-1.5 text-center text-[11px] text-zinc-500">
                <KeyRound className="h-3 w-3" />
                Idempotency-Key <span className="font-mono text-zinc-400">{idempotencyKey.current.slice(0, 8)}…</span>{" "}
                — safe to retry, you will never be charged twice.
              </p>
              </form>
              )}
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
}
