"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { motion } from "framer-motion";
import { ArrowLeft, Ban, Download, Loader2, PartyPopper, Printer, XCircle } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import type { BookingResponse } from "@/lib/types";
import { seatLabel } from "@/lib/format";
import { ETicket, QR_CANVAS_ID } from "@/components/ETicket";
import { useRequireAuth } from "@/components/AuthProvider";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { useCancelBooking } from "@/hooks/useCancelBooking";

export default function BookingPage() {
  const { reference } = useParams<{ reference: string }>();
  const [booking, setBooking] = useState<BookingResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const user = useRequireAuth();
  const cancel = useCancelBooking(useCallback((updated: BookingResponse) => setBooking(updated), []));

  useEffect(() => {
    if (!reference || !user) return;
    const cached = window.sessionStorage.getItem(`stagepass.booking.${reference}`);
    if (cached) {
      try {
        setBooking(JSON.parse(cached) as BookingResponse);
      } catch {
        /* ignore corrupt cache, fetch below */
      }
    }
    api
      .getBooking(reference)
      .then((b) => {
        setBooking(b);
        setError(null);
      })
      .catch((err) => {
        if (err instanceof ApiError && err.status === 404) {
          // Not on this account (or never existed): never show a cached copy from another sign-in.
          setBooking(null);
          setError("We couldn't find this booking on your account.");
        } else if (!cached) {
          setError(err instanceof ApiError ? err.message : "Failed to load booking");
        }
      });
  }, [reference, user]);

  const downloadQr = () => {
    const canvas = document.getElementById(QR_CANVAS_ID) as HTMLCanvasElement | null;
    if (!canvas || !booking) return;
    const link = document.createElement("a");
    link.download = `StagePass-${booking.bookingReference}-QR.png`;
    link.href = canvas.toDataURL("image/png");
    link.click();
  };

  if (error) {
    return (
      <div className="glass mx-auto mt-16 max-w-md p-8 text-center">
        <p className="text-lg font-semibold text-white">Ticket not found</p>
        <p className="mt-2 text-sm text-zinc-400">{error}</p>
        <Link href="/" className="btn-primary mt-6">
          Browse events
        </Link>
      </div>
    );
  }

  if (!booking || !user) {
    return (
      <div className="grid h-96 place-items-center text-zinc-500">
        <Loader2 className="h-6 w-6 animate-spin" />
      </div>
    );
  }

  const cancelled = booking.status === "CANCELLED";

  return (
    <div className="space-y-6">
      <div className="no-print flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <Link href="/my-bookings" className="inline-flex items-center gap-1.5 text-sm text-zinc-400 transition hover:text-white">
            <ArrowLeft className="h-4 w-4" /> My bookings
          </Link>
          {cancelled ? (
            <>
              <h2 className="mt-2 flex items-center gap-2 text-2xl font-semibold tracking-tight text-white">
                <Ban className="h-6 w-6 text-rose-300" /> Booking cancelled
              </h2>
              <p className="mt-1 text-sm text-zinc-400">
                This ticket is no longer valid
                {booking.cancelledAt ? ` (cancelled ${new Date(booking.cancelledAt).toLocaleString("en-IN")})` : ""}. Its seats
                went back on sale.{" "}
                <Link href={`/events/${booking.eventId}`} className="text-emerald-300 hover:text-emerald-200">
                  Book again
                </Link>
              </p>
            </>
          ) : (
            <>
              <motion.h2
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                className="mt-2 flex items-center gap-2 text-2xl font-semibold tracking-tight text-white"
              >
                <PartyPopper className="h-6 w-6 text-amber-300" /> Booking confirmed
              </motion.h2>
              <p className="mt-1 text-sm text-zinc-400">
                Your seats are locked in. This ticket is saved in My bookings for{" "}
                <span className="text-zinc-200">{booking.userEmail}</span>.
              </p>
            </>
          )}
        </div>
        <div className="flex flex-wrap gap-2">
          {booking.cancellable && (
            <button onClick={() => cancel.ask(booking)} className="btn-ghost text-rose-300 hover:border-rose-400/30">
              <XCircle className="h-4 w-4" /> Cancel booking
            </button>
          )}
          {!cancelled && (
            <>
              <button onClick={downloadQr} className="btn-ghost">
                <Download className="h-4 w-4" /> Download QR
              </button>
              <button onClick={() => window.print()} className="btn-primary">
                <Printer className="h-4 w-4" /> Print / Save PDF
              </button>
            </>
          )}
        </div>
      </div>

      <div className={cancelled ? "relative opacity-50 grayscale" : ""}>
        <ETicket booking={booking} />
      </div>

      <ConfirmDialog
        open={cancel.target !== null}
        title="Cancel this booking?"
        description={
          <>
            Seats {booking.seats.map((s) => seatLabel(s.rowLabel, s.seatNumber)).join(", ")} go back on sale straight away
            and this can&apos;t be undone.
          </>
        }
        confirmLabel="Cancel booking"
        busy={cancel.busy}
        onConfirm={() => void cancel.confirm()}
        onCancel={cancel.dismiss}
      />
    </div>
  );
}
