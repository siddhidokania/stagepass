"use client";

import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { motion } from "framer-motion";
import { ArrowLeft, CalendarDays, Fingerprint, Heart, Lock, MapPin, Ticket, Users } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { MAX_SEATS } from "@/lib/config";
import { CATEGORY_STYLES, formatEventDate, seatLabel } from "@/lib/format";
import { getSessionId, shortSession } from "@/lib/session";
import type { BookingResponse, EventCategory, SeatView } from "@/lib/types";
import { useSeatSync } from "@/hooks/useSeatSync";
import { SeatMap } from "@/components/SeatMap";
import { CheckoutBar } from "@/components/CheckoutBar";
import { CheckoutModal } from "@/components/CheckoutModal";
import { WishlistButton } from "@/components/WishlistButton";
import { SyncBadge } from "@/components/SyncBadge";
import { useToast } from "@/components/Toast";

export default function EventSeatPage() {
  const params = useParams<{ id: string }>();
  const eventId = params.id;
  const router = useRouter();
  const toast = useToast();

  const [sessionId, setSessionId] = useState("");
  useEffect(() => setSessionId(getSessionId()), []);

  const { event, seats, mySeats, mode, loading, error, notFound, clockOffsetMs, refresh, markMine, unmarkMine } =
    useSeatSync(eventId, sessionId, {
      onOwnHoldsExpired: (count) =>
        toast.show("error", "Your hold expired", `${count} seat${count > 1 ? "s were" : " was"} released back to the pool.`),
    });

  const [pendingIds, setPendingIds] = useState<Set<string>>(new Set());
  const [checkoutOpen, setCheckoutOpen] = useState(false);

  const setPending = useCallback((ids: string[], on: boolean) => {
    setPendingIds((prev) => {
      const next = new Set(prev);
      ids.forEach((id) => (on ? next.add(id) : next.delete(id)));
      return next;
    });
  }, []);

  const handleApiError = useCallback(
    (err: unknown, seat?: SeatView) => {
      const apiErr = err instanceof ApiError ? err : null;
      const label = seat ? seatLabel(seat.rowLabel, seat.seatNumber) : "Seat";
      if (apiErr?.status === 409) {
        toast.show("error", `${label} was just taken`, "Another buyer locked it a moment before you. Pick another seat.");
      } else if (apiErr?.status === 429) {
        toast.show("error", "Slow down", apiErr.message);
      } else {
        toast.show("error", "Something went wrong", apiErr?.message ?? "Please try again.");
      }
    },
    [toast],
  );

  const releaseSeats = useCallback(
    async (ids: string[]) => {
      if (ids.length === 0) return;
      setPending(ids, true);
      unmarkMine(ids, "AVAILABLE");
      try {
        await api.releaseSeats(eventId, ids, sessionId);
      } catch (err) {
        handleApiError(err);
        void refresh();
      } finally {
        setPending(ids, false);
      }
    },
    [eventId, sessionId, setPending, unmarkMine, handleApiError, refresh],
  );

  const toggleSeat = useCallback(
    async (seat: SeatView) => {
      if (!sessionId || pendingIds.has(seat.id)) return;
      if (seat.status === "HELD" && seat.heldByYou) {
        await releaseSeats([seat.id]);
        return;
      }
      if (seat.status !== "AVAILABLE") return;
      if (mySeats.length >= MAX_SEATS) {
        toast.show("info", `Maximum ${MAX_SEATS} seats per order`, "Release a seat to pick a different one.");
        return;
      }
      setPending([seat.id], true);
      markMine([seat.id]);
      try {
        const res = await api.holdSeats(eventId, [seat.id], sessionId);
        markMine(res.heldSeatIds, res.expiresAt);
      } catch (err) {
        unmarkMine([seat.id]);
        handleApiError(err, seat);
        void refresh();
      } finally {
        setPending([seat.id], false);
      }
    },
    [sessionId, pendingIds, mySeats.length, eventId, setPending, markMine, unmarkMine, releaseSeats, handleApiError, refresh, toast],
  );

  useEffect(() => {
    if (checkoutOpen && mySeats.length === 0) setCheckoutOpen(false);
  }, [checkoutOpen, mySeats.length]);

  const onBooked = useCallback(
    (booking: BookingResponse, replayed: boolean) => {
      try {
        window.sessionStorage.setItem(`stagepass.booking.${booking.bookingReference}`, JSON.stringify(booking));
      } catch {
        /* storage full or disabled: the ticket page will fetch from the API */
      }
      unmarkMine(
        booking.seats.map((s) => s.id),
        "BOOKED",
      );
      setCheckoutOpen(false);
      toast.show("success", replayed ? "Booking already confirmed" : "You're going! 🎉", `Reference ${booking.bookingReference}`);
      router.push(`/bookings/${booking.bookingReference}`);
    },
    [router, toast, unmarkMine],
  );

  const onHoldLost = useCallback(
    (message: string) => {
      setCheckoutOpen(false);
      toast.show("error", "Could not confirm", message);
      void refresh();
    },
    [refresh, toast],
  );

  if (notFound) {
    return (
      <div className="glass mx-auto mt-16 max-w-md p-8 text-center">
        <p className="text-lg font-semibold text-white">Event not found</p>
        <p className="mt-2 text-sm text-zinc-400">This event does not exist or was removed.</p>
        <Link href="/" className="btn-primary mt-6">
          Browse events
        </Link>
      </div>
    );
  }

  return (
    <div className="space-y-6">
      <Link href="/" className="inline-flex items-center gap-1.5 text-sm text-zinc-400 transition hover:text-white">
        <ArrowLeft className="h-4 w-4" /> All events
      </Link>

      <motion.section
        initial={{ opacity: 0, y: 10 }}
        animate={{ opacity: 1, y: 0 }}
        className="glass relative overflow-hidden"
      >
        <div className="absolute inset-0 opacity-25" style={{ background: event?.bannerGradient }} />
        <div className="absolute inset-0 bg-gradient-to-r from-ink-950 via-ink-950/80 to-ink-950/40" />
        <div className="relative flex flex-col gap-5 p-5 sm:p-7 lg:flex-row lg:items-end lg:justify-between">
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-2">
              <SyncBadge mode={mode} />
              {sessionId && (
                <span
                  className="inline-flex items-center gap-1.5 rounded-full border border-white/10 bg-white/5 px-2.5 py-1 font-mono text-xs text-zinc-400"
                  title="Each tab is a separate buyer session"
                >
                  <Fingerprint className="h-3.5 w-3.5" /> Tab session {shortSession(sessionId)}
                </span>
              )}
            </div>
            {event ? (
              <>
                <div className="mt-3 flex items-start gap-3">
                  <h1 className="text-2xl font-semibold tracking-tight text-white sm:text-3xl">{event.title}</h1>
                  <WishlistButton eventId={event.id} title={event.title} size="sm" className="mt-1 shrink-0" />
                </div>
                <div className="mt-2 flex flex-wrap gap-x-5 gap-y-1 text-sm text-zinc-400">
                  <span className="flex items-center gap-1.5">
                    <MapPin className="h-4 w-4 text-zinc-500" /> {event.venue}
                  </span>
                  <span className="flex items-center gap-1.5">
                    <CalendarDays className="h-4 w-4 text-zinc-500" /> {formatEventDate(event.eventDate)} IST
                  </span>
                  <CategoryLink category={event.category} city={event.city} />
                  {event.interestedCount > 0 && (
                    <span className="flex items-center gap-1.5 text-rose-200/80">
                      <Heart className="h-4 w-4 text-rose-300/70" /> {event.interestedCount} interested
                    </span>
                  )}
                </div>
              </>
            ) : (
              <div className="mt-3 space-y-2">
                <div className="h-8 w-80 max-w-full animate-pulse rounded bg-white/[0.06]" />
                <div className="h-4 w-60 animate-pulse rounded bg-white/[0.04]" />
              </div>
            )}
          </div>
          {event && (
            <div className="flex gap-2">
              <Stat icon={<Users className="h-3.5 w-3.5" />} label="Available" value={event.availableSeats} tone="text-emerald-300" />
              <Stat icon={<Lock className="h-3.5 w-3.5" />} label="Held" value={event.heldSeats} tone="text-amber-300" />
              <Stat icon={<Ticket className="h-3.5 w-3.5" />} label="Sold" value={event.bookedSeats} tone="text-zinc-300" />
            </div>
          )}
        </div>
      </motion.section>

      {error && !loading && (
        <div className="glass border-rose-400/20 p-4 text-sm text-rose-200">
          {error} {mode === "polling" && <span className="text-zinc-400">(retrying every 2s)</span>}
        </div>
      )}

      {loading ? (
        <div className="glass grid h-96 place-items-center text-sm text-zinc-500">Loading live seat map…</div>
      ) : (
        <SeatMap seats={seats} pendingIds={pendingIds} onToggle={toggleSeat} />
      )}

      <p className="text-center text-xs text-zinc-500">
        Tap a seat to lock it for 5 minutes. Tap it again to release. Open this page in another tab to see locks sync live.
      </p>

      <CheckoutBar
        seats={mySeats}
        clockOffsetMs={clockOffsetMs}
        onCheckout={() => setCheckoutOpen(true)}
        onClear={() => void releaseSeats(mySeats.map((s) => s.id))}
      />

      {event && (
        <CheckoutModal
          open={checkoutOpen}
          event={event}
          seats={mySeats}
          sessionId={sessionId}
          clockOffsetMs={clockOffsetMs}
          onClose={() => setCheckoutOpen(false)}
          onBooked={onBooked}
          onHoldLost={onHoldLost}
        />
      )}
    </div>
  );
}

function Stat({ icon, label, value, tone }: { icon: React.ReactNode; label: string; value: number; tone: string }) {
  return (
    <div className="min-w-[88px] rounded-xl border border-white/[0.07] bg-black/20 px-3 py-2 backdrop-blur">
      <p className="label-caps flex items-center gap-1">
        {icon}
        {label}
      </p>
      <motion.p
        key={value}
        initial={{ y: -6, opacity: 0 }}
        animate={{ y: 0, opacity: 1 }}
        className={`font-mono text-xl font-semibold ${tone}`}
      >
        {value}
      </motion.p>
    </div>
  );
}

/** "Comedy · Mumbai", linking back to the home page filtered to more of the same. */
function CategoryLink({ category, city }: { category: EventCategory; city: string }) {
  const style = CATEGORY_STYLES[category];
  if (!style) return null;
  return (
    <Link
      href={`/?category=${category.toLowerCase()}&city=${encodeURIComponent(city)}`}
      className="flex items-center gap-1.5 transition hover:text-white"
      title={`More ${style.label.toLowerCase()} in ${city}`}
    >
      <style.icon className="h-4 w-4 text-zinc-500" />
      {style.label} · {city}
    </Link>
  );
}
