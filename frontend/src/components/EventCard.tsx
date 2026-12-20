"use client";

import Link from "next/link";
import { motion } from "framer-motion";
import { ArrowRight, CalendarDays, Heart, Lock, MapPin, Users } from "lucide-react";
import type { EventSummary } from "@/lib/types";
import { CATEGORY_STYLES, formatEventDate, formatPrice, formatShortDate } from "@/lib/format";
import { WishlistButton } from "./WishlistButton";

export function EventCard({ event, index }: { event: EventSummary; index: number }) {
  const { day, month } = formatShortDate(event.eventDate);
  const soldPct = event.totalSeats ? Math.round((event.bookedSeats / event.totalSeats) * 100) : 0;
  const soldOut = event.availableSeats === 0 && event.heldSeats === 0;
  const fewLeft = !soldOut && event.availableSeats <= 10;
  const category = CATEGORY_STYLES[event.category];

  return (
    <motion.article
      initial={{ opacity: 0, y: 18 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ delay: index * 0.08, duration: 0.45, ease: [0.22, 1, 0.36, 1] }}
      whileHover={{ y: -4 }}
      className="glass group relative flex flex-col overflow-hidden"
    >
      <div
        className="relative h-40 overflow-hidden"
        style={{ background: event.bannerGradient ?? "linear-gradient(135deg,#10b981,#6366f1)" }}
      >
        <div className="absolute inset-0 bg-grid-fade bg-[size:22px_22px] opacity-40 mix-blend-overlay" />
        <div className="absolute inset-0 bg-gradient-to-t from-ink-950 via-ink-950/20 to-transparent" />
        <div className="absolute left-4 top-4 flex flex-col items-center rounded-xl border border-white/20 bg-black/30 px-3 py-1.5 backdrop-blur-md">
          <span className="text-xl font-bold leading-none text-white">{day}</span>
          <span className="text-[10px] font-semibold tracking-widest text-white/80">{month}</span>
        </div>
        <WishlistButton eventId={event.id} title={event.title} className="absolute right-4 top-4" />
        <div className="absolute bottom-3 left-4 flex items-center gap-2">
          {category && (
            <span
              className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-[11px] font-semibold backdrop-blur-md ${category.chip}`}
            >
              <category.icon className="h-3 w-3" />
              {category.label}
            </span>
          )}
          <span className="flex items-center gap-1.5 rounded-full border border-white/15 bg-black/35 px-2.5 py-1 text-[11px] font-medium text-white backdrop-blur-md">
            <span className="relative flex h-2 w-2">
              <span className="absolute inline-flex h-full w-full animate-ping rounded-full bg-emerald-400 opacity-75" />
              <span className="relative inline-flex h-2 w-2 rounded-full bg-emerald-400" />
            </span>
            LIVE
          </span>
        </div>
      </div>

      <div className="flex flex-1 flex-col gap-4 p-5">
        <div>
          <h3 className="text-lg font-semibold leading-snug tracking-tight text-white">{event.title}</h3>
          <div className="mt-2 space-y-1.5 text-sm text-zinc-400">
            <p className="flex items-center gap-2">
              <MapPin className="h-4 w-4 shrink-0 text-zinc-500" />
              {event.venue}
            </p>
            <p className="flex items-center gap-2">
              <CalendarDays className="h-4 w-4 shrink-0 text-zinc-500" />
              {formatEventDate(event.eventDate)} IST
            </p>
            {event.interestedCount > 0 && (
              <p className="flex items-center gap-2 text-rose-200/80">
                <Heart className="h-4 w-4 shrink-0 text-rose-300/70" />
                {event.interestedCount} {event.interestedCount === 1 ? "person is" : "people are"} interested
              </p>
            )}
          </div>
        </div>

        <div className="grid grid-cols-2 gap-2 text-sm">
          <div className="rounded-xl border border-white/[0.06] bg-white/[0.02] p-3">
            <p className="label-caps flex items-center gap-1.5">
              <Users className="h-3 w-3" /> Available
            </p>
            <p className="mt-1 font-mono text-lg font-semibold text-emerald-300">
              {event.availableSeats}
              <span className="text-sm text-zinc-500">/{event.totalSeats}</span>
            </p>
          </div>
          <div className="rounded-xl border border-white/[0.06] bg-white/[0.02] p-3">
            <p className="label-caps flex items-center gap-1.5">
              <Lock className="h-3 w-3" /> Held now
            </p>
            <p className="mt-1 font-mono text-lg font-semibold text-amber-300">{event.heldSeats}</p>
          </div>
        </div>

        <div>
          <div className="mb-1.5 flex justify-between text-xs text-zinc-500">
            <span>{soldPct}% sold</span>
            {fewLeft && <span className="font-medium text-amber-300">Only {event.availableSeats} left</span>}
            {soldOut && <span className="font-medium text-rose-300">Sold out</span>}
          </div>
          <div className="h-1.5 overflow-hidden rounded-full bg-white/[0.06]">
            <motion.div
              className="h-full rounded-full bg-gradient-to-r from-emerald-400 via-indigo-400 to-fuchsia-400"
              initial={{ width: 0 }}
              animate={{ width: `${soldPct}%` }}
              transition={{ duration: 0.8, ease: "easeOut" }}
            />
          </div>
        </div>

        <div className="mt-auto flex items-end justify-between gap-3 pt-1">
          <div>
            <p className="label-caps">Starting at</p>
            <p className="text-xl font-semibold text-white">{formatPrice(event.startingPrice)}</p>
          </div>
          <Link href={`/events/${event.id}`} className="btn-primary group/btn" aria-disabled={soldOut}>
            Select Seats
            <ArrowRight className="h-4 w-4 transition group-hover/btn:translate-x-0.5" />
          </Link>
        </div>
      </div>
    </motion.article>
  );
}

export function EventCardSkeleton() {
  return (
    <div className="glass overflow-hidden">
      <div className="h-40 animate-shimmer bg-[linear-gradient(90deg,rgba(255,255,255,0.03),rgba(255,255,255,0.08),rgba(255,255,255,0.03))] bg-[length:200%_100%]" />
      <div className="space-y-3 p-5">
        <div className="h-5 w-3/4 rounded bg-white/[0.06]" />
        <div className="h-4 w-1/2 rounded bg-white/[0.04]" />
        <div className="h-16 rounded-xl bg-white/[0.04]" />
        <div className="h-10 rounded-xl bg-white/[0.04]" />
      </div>
    </div>
  );
}
