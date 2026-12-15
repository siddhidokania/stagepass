"use client";

import { useCallback, useEffect, useState } from "react";
import { motion } from "framer-motion";
import { Activity, Database, KeyRound, ShieldCheck, Zap } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import type { EventSummary } from "@/lib/types";
import { DemoBanner } from "@/components/DemoBanner";
import { EventCard, EventCardSkeleton } from "@/components/EventCard";

const PILLARS = [
  {
    icon: Zap,
    title: "Redis SETNX holds",
    body: "Each seat is an atomic SET NX EX 300 lock. One buyer wins, everyone else sees it lock in real time.",
    accent: "text-emerald-300 bg-emerald-400/10",
  },
  {
    icon: Database,
    title: "Optimistic locking",
    body: "PostgreSQL rows carry a @Version column, so a racing transaction can never overwrite a sold seat.",
    accent: "text-indigo-300 bg-indigo-400/10",
  },
  {
    icon: KeyRound,
    title: "Idempotent checkout",
    body: "Every payment carries an Idempotency-Key. Retries and double-clicks replay the same ticket.",
    accent: "text-fuchsia-300 bg-fuchsia-400/10",
  },
  {
    icon: ShieldCheck,
    title: "Anti-scalper limits",
    body: "A Redis rate limiter caps seat holds at 20 per minute per IP and session.",
    accent: "text-amber-300 bg-amber-400/10",
  },
];

export default function HomePage() {
  const [events, setEvents] = useState<EventSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setEvents(await api.listEvents());
      setError(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Failed to load events");
    }
  }, []);

  useEffect(() => {
    void load();
    const id = window.setInterval(() => void load(), 5000);
    return () => window.clearInterval(id);
  }, [load]);

  return (
    <div className="space-y-12">
      <section className="relative pt-8 sm:pt-14">
        <motion.div
          initial={{ opacity: 0, y: 12 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.5 }}
          className="max-w-3xl"
        >
          <span className="inline-flex items-center gap-2 rounded-full border border-emerald-400/25 bg-emerald-400/[0.07] px-3 py-1 text-xs font-medium text-emerald-300">
            <Activity className="h-3.5 w-3.5" />
            Live concurrency engine
          </span>
          <h1 className="mt-5 text-4xl font-semibold leading-[1.05] tracking-tight text-white sm:text-6xl">
            Flash-sale ticketing with <span className="text-gradient">zero double-booking.</span>
          </h1>
          <p className="mt-5 max-w-2xl text-base leading-relaxed text-zinc-400 sm:text-lg">
            StagePass holds your seats for five minutes with distributed Redis locks, confirms them in a single ACID
            transaction guarded by optimistic locking, and streams every lock and sale to every open screen over
            WebSockets.
          </p>
        </motion.div>

        <div className="mt-10 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          {PILLARS.map((pillar, i) => (
            <motion.div
              key={pillar.title}
              initial={{ opacity: 0, y: 10 }}
              animate={{ opacity: 1, y: 0 }}
              transition={{ delay: 0.1 + i * 0.06 }}
              className="glass p-4"
            >
              <span className={`grid h-9 w-9 place-items-center rounded-lg ${pillar.accent}`}>
                <pillar.icon className="h-[18px] w-[18px]" />
              </span>
              <p className="mt-3 text-sm font-semibold text-white">{pillar.title}</p>
              <p className="mt-1 text-[13px] leading-relaxed text-zinc-400">{pillar.body}</p>
            </motion.div>
          ))}
        </div>
      </section>

      <DemoBanner firstEventId={events?.[0]?.id} />

      <section>
        <div className="mb-5 flex items-end justify-between">
          <div>
            <p className="label-caps">On sale now</p>
            <h2 className="mt-1 text-2xl font-semibold tracking-tight text-white">Upcoming events</h2>
          </div>
          <p className="hidden text-xs text-zinc-500 sm:block">Availability refreshes every 5s</p>
        </div>

        {error && (
          <div className="glass mb-5 border-rose-400/20 p-4 text-sm text-rose-200">
            {error}{" "}
            <button onClick={() => void load()} className="ml-2 underline underline-offset-2">
              Retry
            </button>
          </div>
        )}

        <div className="grid gap-5 md:grid-cols-2 xl:grid-cols-3">
          {events === null && !error && [0, 1, 2].map((i) => <EventCardSkeleton key={i} />)}
          {events?.map((event, i) => <EventCard key={event.id} event={event} index={i} />)}
        </div>
        {events?.length === 0 && <p className="text-sm text-zinc-500">No events yet. The backend seeds 3 on first boot.</p>}
      </section>
    </div>
  );
}
