"use client";

import { useEffect, useRef, useState } from "react";
import { AnimatePresence, motion } from "framer-motion";
import { BadgePercent, Check, CreditCard, KeyRound, Loader2, Lock, Mail, User, X } from "lucide-react";
import { api, ApiError, errorMessage } from "@/lib/api";
import type { BookingResponse, Coupon, CouponPreview, EventSummary, SeatView } from "@/lib/types";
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

  // Offers. `applied` is the server's answer to "what would this code save me?" (nothing is used up until Pay).
  const [offers, setOffers] = useState<Coupon[]>([]);
  const [couponInput, setCouponInput] = useState("");
  const [applied, setApplied] = useState<CouponPreview | null>(null);
  const [couponError, setCouponError] = useState<string | null>(null);
  const [applying, setApplying] = useState(false);

  useEffect(() => {
    if (open) {
      idempotencyKey.current = uuidv4();
      setError(null);
      setApplied(null);
      setCouponInput("");
      setCouponError(null);
      api.coupons().then(setOffers).catch(() => setOffers([]));
      setTimeout(() => payButton.current?.focus(), 50);
    }
  }, [open]);

  /**
   * Changing the coupon changes what the Pay request will contain, so it must get a fresh Idempotency-Key: the server
   * refuses to reuse a key for a different request (that is how it tells a retry apart from a new purchase).
   */
  const applyCoupon = async (rawCode: string) => {
    const code = rawCode.trim().toUpperCase();
    if (!code || seats.length === 0) return;
    setApplying(true);
    setCouponError(null);
    try {
      const preview = await api.previewCoupon(code, event.id, seats.map((s) => s.id));
      setApplied(preview);
      setCouponInput(preview.code);
      idempotencyKey.current = uuidv4();
    } catch (err) {
      setApplied(null);
      setCouponError(errorMessage(err, "That code couldn't be applied."));
    } finally {
      setApplying(false);
    }
  };

  const removeCoupon = () => {
    setApplied(null);
    setCouponInput("");
    setCouponError(null);
    idempotencyKey.current = uuidv4();
  };

  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && !submitting && onClose();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [open, submitting, onClose]);

  const earliestExpiry = seats.map((s) => s.expiresAt).filter((x): x is string => Boolean(x)).sort()[0];
  const remaining = useCountdown(open ? earliestExpiry : null, clockOffsetMs);
  const subtotal = seats.reduce((sum, s) => sum + s.price, 0);
  const discount = applied?.discount ?? 0;
  const total = subtotal - discount;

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
          couponCode: applied?.code,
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
      } else if (apiErr?.status === 422 && applied) {
        // The coupon stopped working between Apply and Pay (e.g. it just ran out). Seats are still held.
        setApplied(null);
        idempotencyKey.current = uuidv4();
        setCouponError(apiErr.message);
        setError("The offer was removed. Your seats are still held, so you can pay the full price or try another code.");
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
                {applied && (
                  <div className="mt-3 space-y-1 border-t border-white/[0.06] pt-3 text-sm">
                    <div className="flex justify-between text-zinc-400">
                      <span>Subtotal</span>
                      <span>{formatPrice(subtotal)}</span>
                    </div>
                    <div className="flex justify-between text-emerald-300">
                      <span>
                        Offer <span className="font-mono font-semibold">{applied.code}</span>
                      </span>
                      <span>−{formatPrice(discount)}</span>
                    </div>
                  </div>
                )}
                <div className="mt-3 flex items-center justify-between border-t border-white/[0.06] pt-3 text-sm">
                  <span className="flex items-center gap-1.5 text-amber-200">
                    <Lock className="h-3.5 w-3.5" /> Held for{" "}
                    <span className="font-mono tabular-nums">{remaining === null ? "--:--" : formatCountdown(remaining)}</span>
                  </span>
                  <span className="text-right">
                    {applied && <span className="mr-2 text-sm text-zinc-500 line-through">{formatPrice(subtotal)}</span>}
                    <span className="text-lg font-semibold text-white">{formatPrice(total)}</span>
                  </span>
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

                <OffersBox
                  offers={offers}
                  subtotal={subtotal}
                  input={couponInput}
                  onInput={(v) => {
                    setCouponInput(v);
                    setCouponError(null);
                  }}
                  applied={applied}
                  applying={applying}
                  error={couponError}
                  disabled={submitting}
                  onApply={applyCoupon}
                  onRemove={removeCoupon}
                />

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

interface OffersBoxProps {
  offers: Coupon[];
  subtotal: number;
  input: string;
  onInput: (value: string) => void;
  applied: CouponPreview | null;
  applying: boolean;
  error: string | null;
  disabled: boolean;
  onApply: (code: string) => void;
  onRemove: () => void;
}

/** Coupon code field plus the list of current offers. Tapping an offer applies it. */
function OffersBox({ offers, subtotal, input, onInput, applied, applying, error, disabled, onApply, onRemove }: OffersBoxProps) {
  return (
    <div className="space-y-2.5 rounded-xl border border-white/[0.07] bg-white/[0.02] p-3">
      <p className="label-caps flex items-center gap-1.5">
        <BadgePercent className="h-3.5 w-3.5" /> Offers
      </p>

      {applied ? (
        <div className="flex items-center justify-between gap-3 rounded-lg border border-emerald-400/30 bg-emerald-400/10 px-3 py-2">
          <div className="min-w-0">
            <p className="flex items-center gap-1.5 text-sm font-semibold text-emerald-200">
              <Check className="h-4 w-4" /> {applied.code} applied, you save {formatPrice(applied.discount)}
            </p>
            <p className="truncate text-xs text-emerald-200/70">{applied.description}</p>
          </div>
          <button
            type="button"
            onClick={onRemove}
            disabled={disabled}
            className="shrink-0 text-xs text-zinc-400 underline-offset-2 hover:text-white hover:underline"
          >
            Remove
          </button>
        </div>
      ) : (
        <div className="flex gap-2">
          <input
            value={input}
            onChange={(e) => onInput(e.target.value.toUpperCase())}
            onKeyDown={(e) => {
              if (e.key === "Enter") {
                // Enter applies the code instead of submitting the payment form.
                e.preventDefault();
                onApply(input);
              }
            }}
            maxLength={30}
            placeholder="Enter coupon code"
            aria-label="Coupon code"
            className="min-w-0 flex-1 rounded-lg border border-white/10 bg-white/[0.03] px-3 py-2 font-mono text-sm uppercase text-white placeholder:font-sans placeholder:normal-case placeholder:text-zinc-500 focus:border-emerald-400/50 focus:outline-none"
          />
          <button
            type="button"
            onClick={() => onApply(input)}
            disabled={!input.trim() || applying || disabled}
            className="rounded-lg border border-white/15 px-3.5 text-sm font-medium text-white transition hover:bg-white/[0.06] disabled:opacity-40"
          >
            {applying ? <Loader2 className="h-4 w-4 animate-spin" /> : "Apply"}
          </button>
        </div>
      )}

      {error && <p className="text-xs text-rose-300">{error}</p>}

      {!applied && offers.length > 0 && (
        <ul className="space-y-1.5">
          {offers.map((offer) => {
            const short = offer.minOrderAmount - subtotal;
            return (
              <li key={offer.code}>
                <button
                  type="button"
                  onClick={() => onApply(offer.code)}
                  disabled={applying || disabled || short > 0}
                  className="flex w-full items-start gap-2.5 rounded-lg px-2 py-1.5 text-left transition hover:bg-white/[0.04] disabled:cursor-not-allowed disabled:opacity-50"
                >
                  <span className="mt-0.5 rounded border border-dashed border-emerald-300/50 px-1.5 py-0.5 font-mono text-[11px] font-semibold text-emerald-200">
                    {offer.code}
                  </span>
                  <span className="min-w-0 text-xs leading-relaxed text-zinc-400">
                    {offer.description}
                    {short > 0 && <span className="block text-amber-300/80">Add {formatPrice(short)} more to use this</span>}
                    {offer.usesLeft !== undefined && offer.usesLeft !== null && short <= 0 && (
                      <span className="block text-amber-300/80">Only {offer.usesLeft} left</span>
                    )}
                  </span>
                </button>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}
