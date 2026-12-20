"use client";

import Link from "next/link";
import { useCallback, useEffect, useMemo, useState } from "react";
import { motion } from "framer-motion";
import { CalendarDays, Loader2, MapPin, RefreshCw, Ticket, TicketX, XCircle } from "lucide-react";
import { api, errorMessage } from "@/lib/api";
import type { BookingResponse } from "@/lib/types";
import { formatEventDate, formatPrice, formatShortDate, seatLabel } from "@/lib/format";
import { useRequireAuth } from "@/components/AuthProvider";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { useCancelBooking } from "@/hooks/useCancelBooking";

type Tab = "upcoming" | "past" | "cancelled";

const TABS: { id: Tab; label: string }[] = [
  { id: "upcoming", label: "Upcoming" },
  { id: "past", label: "Past" },
  { id: "cancelled", label: "Cancelled" },
];

function tabOf(b: BookingResponse, now: number): Tab {
  if (b.status === "CANCELLED") return "cancelled";
  return new Date(b.eventDate).getTime() >= now ? "upcoming" : "past";
}

export default function MyBookingsPage() {
  const user = useRequireAuth();
  const [bookings, setBookings] = useState<BookingResponse[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [tab, setTab] = useState<Tab>("upcoming");
  const [loading, setLoading] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setBookings(await api.myBookings());
      setError(null);
    } catch (err) {
      setError(errorMessage(err, "Could not load your bookings."));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (user) void load();
  }, [user, load]);

  const cancel = useCancelBooking(
    useCallback((updated: BookingResponse) => {
      setBookings((list) => list?.map((b) => (b.bookingId === updated.bookingId ? updated : b)) ?? null);
    }, []),
  );

  const grouped = useMemo(() => {
    const now = Date.now();
    const groups: Record<Tab, BookingResponse[]> = { upcoming: [], past: [], cancelled: [] };
    (bookings ?? []).forEach((b) => groups[tabOf(b, now)].push(b));
    // Upcoming: soonest show first. Past and cancelled: most recent first.
    groups.upcoming.sort((a, b) => a.eventDate.localeCompare(b.eventDate));
    groups.past.sort((a, b) => b.eventDate.localeCompare(a.eventDate));
    return groups;
  }, [bookings]);

  const totals = useMemo(() => {
    const active = (bookings ?? []).filter((b) => b.status === "CONFIRMED");
    return {
      tickets: active.reduce((n, b) => n + b.seats.length, 0),
      spent: active.reduce((n, b) => n + b.totalAmount, 0),
    };
  }, [bookings]);

  if (!user || (bookings === null && !error)) {
    return (
      <div className="grid h-96 place-items-center text-zinc-500">
        <Loader2 className="h-6 w-6 animate-spin" />
      </div>
    );
  }

  const list = grouped[tab];

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p className="label-caps">Hi {user.fullName.split(" ")[0]}</p>
          <h1 className="mt-1 text-3xl font-semibold tracking-tight text-white">My bookings</h1>
          <p className="mt-1 text-sm text-zinc-400">
            {totals.tickets} active ticket{totals.tickets === 1 ? "" : "s"} · {formatPrice(totals.spent)} in confirmed bookings
          </p>
        </div>
        <button onClick={() => void load()} className="btn-ghost self-start sm:self-auto" disabled={loading}>
          <RefreshCw className={`h-4 w-4 ${loading ? "animate-spin" : ""}`} /> Refresh
        </button>
      </div>

      {error && (
        <div className="rounded-xl border border-rose-400/25 bg-rose-500/10 px-4 py-3 text-sm text-rose-200">{error}</div>
      )}

      <div className="flex gap-1 rounded-xl border border-white/[0.07] bg-black/20 p-1 text-sm sm:inline-flex" role="tablist">
        {TABS.map((t) => (
          <button
            key={t.id}
            role="tab"
            aria-selected={tab === t.id}
            onClick={() => setTab(t.id)}
            className={`flex flex-1 items-center justify-center gap-2 rounded-lg px-4 py-2 font-medium transition sm:flex-none ${
              tab === t.id ? "bg-white/[0.08] text-white" : "text-zinc-400 hover:text-zinc-200"
            }`}
          >
            {t.label}
            <span className="rounded-md bg-white/[0.06] px-1.5 text-xs tabular-nums text-zinc-400">{grouped[t.id].length}</span>
          </button>
        ))}
      </div>

      {list.length === 0 ? (
        <EmptyState tab={tab} />
      ) : (
        <div className="grid gap-4 lg:grid-cols-2">
          {list.map((b, i) => (
            <BookingCard key={b.bookingId} booking={b} index={i} onCancel={() => cancel.ask(b)} />
          ))}
        </div>
      )}

      <ConfirmDialog
        open={cancel.target !== null}
        title="Cancel this booking?"
        description={
          cancel.target && (
            <>
              {cancel.target.eventTitle}, seats{" "}
              {cancel.target.seats.map((s) => seatLabel(s.rowLabel, s.seatNumber)).join(", ")}. The seats go back on sale
              straight away and this can&apos;t be undone.
            </>
          )
        }
        confirmLabel="Cancel booking"
        busy={cancel.busy}
        onConfirm={() => void cancel.confirm()}
        onCancel={cancel.dismiss}
      />
    </div>
  );
}

function BookingCard({ booking, index, onCancel }: { booking: BookingResponse; index: number; onCancel: () => void }) {
  const date = formatShortDate(booking.eventDate);
  const cancelled = booking.status === "CANCELLED";
  return (
    <motion.article
      initial={{ opacity: 0, y: 10 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ delay: Math.min(index * 0.04, 0.3) }}
      className={`glass overflow-hidden ${cancelled ? "opacity-70" : ""}`}
    >
      <div className="flex">
        <div className="relative w-20 shrink-0" style={{ background: booking.bannerGradient }}>
          <div className="absolute inset-0 flex flex-col items-center justify-center bg-black/30 text-white">
            <span className="text-2xl font-bold leading-none drop-shadow">{date.day}</span>
            <span className="mt-1 text-xs font-bold tracking-wider drop-shadow">{date.month}</span>
          </div>
        </div>
        <div className="min-w-0 flex-1 p-4">
          <div className="flex items-start justify-between gap-3">
            <h2 className="truncate font-semibold text-white">{booking.eventTitle}</h2>
            <StatusBadge booking={booking} />
          </div>
          <p className="mt-1 flex items-center gap-1.5 truncate text-xs text-zinc-400">
            <CalendarDays className="h-3.5 w-3.5 shrink-0" /> {formatEventDate(booking.eventDate)}
          </p>
          <p className="mt-0.5 flex items-center gap-1.5 truncate text-xs text-zinc-400">
            <MapPin className="h-3.5 w-3.5 shrink-0" /> {booking.venue}
          </p>
          <div className="mt-3 flex flex-wrap gap-1.5">
            {booking.seats.map((s) => (
              <span key={s.id} className="rounded-md bg-white/[0.06] px-2 py-0.5 font-mono text-xs text-zinc-200">
                {seatLabel(s.rowLabel, s.seatNumber)}
              </span>
            ))}
          </div>
          <div className="mt-4 flex flex-wrap items-center justify-between gap-3 border-t border-white/[0.06] pt-3">
            <div className="text-xs text-zinc-500">
              <span className="font-mono text-zinc-300">{booking.bookingReference}</span> · {formatPrice(booking.totalAmount)}
              {booking.couponCode && booking.discountAmount > 0 && (
                <span className="text-emerald-300/80"> (saved {formatPrice(booking.discountAmount)})</span>
              )}
            </div>
            <div className="flex gap-2">
              {booking.cancellable && (
                <button
                  onClick={onCancel}
                  className="inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-medium text-rose-300 transition hover:bg-rose-500/10"
                >
                  <XCircle className="h-3.5 w-3.5" /> Cancel
                </button>
              )}
              <Link
                href={`/bookings/${booking.bookingReference}`}
                className="inline-flex items-center gap-1.5 rounded-lg bg-white/[0.06] px-3 py-1.5 text-xs font-medium text-white transition hover:bg-white/[0.1]"
              >
                <Ticket className="h-3.5 w-3.5" /> {cancelled ? "Details" : "View ticket"}
              </Link>
            </div>
          </div>
        </div>
      </div>
    </motion.article>
  );
}

function StatusBadge({ booking }: { booking: BookingResponse }) {
  if (booking.status === "CANCELLED") {
    return (
      <span className="shrink-0 rounded-md bg-rose-500/15 px-2 py-0.5 text-[11px] font-semibold text-rose-300">Cancelled</span>
    );
  }
  const past = new Date(booking.eventDate).getTime() < Date.now();
  return past ? (
    <span className="shrink-0 rounded-md bg-white/[0.08] px-2 py-0.5 text-[11px] font-semibold text-zinc-300">Attended</span>
  ) : (
    <span className="shrink-0 rounded-md bg-emerald-500/15 px-2 py-0.5 text-[11px] font-semibold text-emerald-300">Confirmed</span>
  );
}

function EmptyState({ tab }: { tab: Tab }) {
  const copy = {
    upcoming: { title: "No upcoming shows", body: "Pick an event and grab your seats; your tickets will appear here." },
    past: { title: "No past shows yet", body: "Shows you've attended will be listed here." },
    cancelled: { title: "Nothing cancelled", body: "Bookings you cancel will show up here." },
  }[tab];
  return (
    <div className="glass grid place-items-center px-6 py-16 text-center">
      <TicketX className="h-10 w-10 text-zinc-600" />
      <p className="mt-4 font-semibold text-white">{copy.title}</p>
      <p className="mt-1 max-w-sm text-sm text-zinc-400">{copy.body}</p>
      {tab === "upcoming" && (
        <Link href="/" className="btn-primary mt-6">
          Browse events
        </Link>
      )}
    </div>
  );
}
