"use client";

import { useEffect, useState } from "react";
import { motion } from "framer-motion";
import { QRCodeCanvas } from "qrcode.react";
import { CalendarDays, CheckCircle2, Crown, MapPin, Ticket, User } from "lucide-react";
import type { BookingResponse } from "@/lib/types";
import { formatEventDate, formatPrice, seatLabel, TIER_STYLES } from "@/lib/format";

export const QR_CANVAS_ID = "stagepass-ticket-qr";

export function ETicket({ booking }: { booking: BookingResponse }) {
  const [verifyUrl, setVerifyUrl] = useState(`/bookings/${booking.bookingReference}`);
  useEffect(() => setVerifyUrl(`${window.location.origin}/bookings/${booking.bookingReference}`), [booking.bookingReference]);

  const hasVip = booking.seats.some((s) => s.tier === "VIP");
  const qrPayload = JSON.stringify({
    ref: booking.bookingReference,
    event: booking.eventId,
    seats: booking.seats.map((s) => seatLabel(s.rowLabel, s.seatNumber)),
    verify: verifyUrl,
  });

  return (
    <motion.div
      initial={{ opacity: 0, y: 24, rotateX: 8 }}
      animate={{ opacity: 1, y: 0, rotateX: 0 }}
      transition={{ duration: 0.6, ease: [0.22, 1, 0.36, 1] }}
      className="print-ticket relative mx-auto w-full max-w-3xl overflow-hidden rounded-3xl border border-white/10 bg-ink-900 shadow-[0_40px_120px_-30px_rgba(16,185,129,0.35)]"
    >
      {/* Header */}
      <div className="relative overflow-hidden p-6 sm:p-8" style={{ background: booking.bannerGradient }}>
        <div className="absolute inset-0 bg-grid-fade bg-[size:24px_24px] opacity-30 mix-blend-overlay" />
        <div className="absolute inset-0 bg-gradient-to-br from-black/10 via-black/30 to-black/60" />
        <div className="relative flex items-start justify-between gap-4">
          <div>
            <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-[0.25em] text-white/80">
              <Ticket className="h-4 w-4" /> StagePass {hasVip ? "VIP " : ""}Digital E-Ticket
            </div>
            <h1 className="mt-3 max-w-xl text-2xl font-bold leading-tight tracking-tight text-white sm:text-3xl">
              {booking.eventTitle}
            </h1>
          </div>
          {hasVip && (
            <span className="inline-flex shrink-0 items-center gap-1.5 rounded-full border border-white/30 bg-black/30 px-3 py-1 text-xs font-bold tracking-wider text-amber-200 backdrop-blur">
              <Crown className="h-3.5 w-3.5" /> VIP ACCESS
            </span>
          )}
        </div>
        <div className="relative mt-5 flex flex-wrap gap-x-6 gap-y-2 text-sm text-white/90">
          <span className="flex items-center gap-1.5">
            <CalendarDays className="h-4 w-4" /> {formatEventDate(booking.eventDate)} IST
          </span>
          <span className="flex items-center gap-1.5">
            <MapPin className="h-4 w-4" /> {booking.venue}
          </span>
        </div>
      </div>

      {/* Perforation */}
      <div className="relative h-0">
        <div className="absolute -left-4 -top-4 h-8 w-8 rounded-full bg-ink-950" />
        <div className="absolute -right-4 -top-4 h-8 w-8 rounded-full bg-ink-950" />
        <div className="absolute inset-x-6 top-0 border-t-2 border-dashed border-white/10" />
      </div>

      {/* Body */}
      <div className="grid gap-6 p-6 sm:grid-cols-[1fr_auto] sm:p-8">
        <div className="space-y-6">
          <div className="grid grid-cols-2 gap-4">
            <Field label="Booking reference">
              <span className="font-mono text-xl font-bold tracking-wider text-emerald-300">{booking.bookingReference}</span>
            </Field>
            <Field label="Status">
              <span className="inline-flex items-center gap-1.5 text-sm font-semibold text-emerald-300">
                <CheckCircle2 className="h-4 w-4" /> {booking.status}
              </span>
            </Field>
            <Field label="Ticket holder">
              <span className="flex items-center gap-1.5 text-sm font-medium text-white">
                <User className="h-4 w-4 text-zinc-500" /> {booking.userName}
              </span>
              <span className="mt-0.5 block truncate text-xs text-zinc-500">{booking.userEmail}</span>
            </Field>
            <Field label="Amount paid">
              <span className="text-xl font-semibold text-white">{formatPrice(booking.totalAmount)}</span>
              {booking.couponCode && booking.discountAmount > 0 && (
                <span className="mt-0.5 block text-xs text-emerald-300">
                  Saved {formatPrice(booking.discountAmount)} with <span className="font-mono font-semibold">{booking.couponCode}</span>
                </span>
              )}
            </Field>
          </div>

          <div>
            <p className="label-caps mb-2">Seats ({booking.seats.length})</p>
            <div className="flex flex-wrap gap-2">
              {booking.seats.map((s) => (
                <div
                  key={s.id}
                  className="flex items-center gap-2 rounded-xl border border-white/10 bg-white/[0.03] px-3 py-2"
                >
                  <span className="font-mono text-lg font-bold text-white">{seatLabel(s.rowLabel, s.seatNumber)}</span>
                  <span className={`text-[10px] font-bold uppercase tracking-wider ${TIER_STYLES[s.tier].text}`}>
                    {TIER_STYLES[s.tier].label}
                  </span>
                </div>
              ))}
            </div>
          </div>
        </div>

        <div className="flex flex-col items-center gap-3 sm:border-l sm:border-dashed sm:border-white/10 sm:pl-8">
          <div className="rounded-2xl bg-white p-3 shadow-glow-emerald">
            <QRCodeCanvas
              id={QR_CANVAS_ID}
              value={qrPayload}
              size={176}
              level="M"
              marginSize={1}
              bgColor="#ffffff"
              fgColor="#09090B"
            />
          </div>
          <p className="text-center text-[11px] leading-relaxed text-zinc-500">
            Scan at the gate
            <br />
            <span className="font-mono text-zinc-400">{booking.bookingReference}</span>
          </p>
        </div>
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/[0.06] bg-white/[0.02] px-6 py-3 text-[11px] text-zinc-500 sm:px-8">
        <span>Issued {new Date(booking.createdAt).toLocaleString("en-IN", { timeZone: "Asia/Kolkata" })} IST</span>
        <span className="font-mono">ID {booking.bookingId.slice(0, 8).toUpperCase()}</span>
      </div>
    </motion.div>
  );
}

function Field({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div>
      <p className="label-caps mb-1">{label}</p>
      {children}
    </div>
  );
}
