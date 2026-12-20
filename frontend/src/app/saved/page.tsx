"use client";

import Link from "next/link";
import { useCallback, useEffect, useMemo, useState } from "react";
import { Heart, Loader2 } from "lucide-react";
import { api, errorMessage } from "@/lib/api";
import type { EventSummary } from "@/lib/types";
import { useRequireAuth } from "@/components/AuthProvider";
import { useWishlist } from "@/components/WishlistProvider";
import { EventCard } from "@/components/EventCard";

export default function SavedEventsPage() {
  const user = useRequireAuth();
  const { savedIds } = useWishlist();
  const [events, setEvents] = useState<EventSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setEvents(await api.wishlist());
      setError(null);
    } catch (err) {
      setError(errorMessage(err, "Could not load your saved events."));
    }
  }, []);

  useEffect(() => {
    if (user) void load();
  }, [user, load]);

  // Un-hearting a card here hides it straight away, without waiting for a reload.
  const visible = useMemo(() => events?.filter((e) => savedIds.has(e.id)) ?? null, [events, savedIds]);
  const now = Date.now();
  const upcoming = visible?.filter((e) => new Date(e.eventDate).getTime() >= now) ?? [];
  const past = visible?.filter((e) => new Date(e.eventDate).getTime() < now) ?? [];

  if (!user || (events === null && !error)) {
    return (
      <div className="grid h-96 place-items-center text-zinc-500">
        <Loader2 className="h-6 w-6 animate-spin" />
      </div>
    );
  }

  return (
    <div className="space-y-8 pt-6">
      <div>
        <p className="label-caps">Your list</p>
        <h1 className="mt-1 text-3xl font-semibold tracking-tight text-white">Saved events</h1>
        <p className="mt-2 text-sm text-zinc-400">Tap the heart on any event to save it here for later.</p>
      </div>

      {error && (
        <div className="glass border-rose-400/20 p-4 text-sm text-rose-200">
          {error}{" "}
          <button onClick={() => void load()} className="ml-2 underline underline-offset-2">
            Retry
          </button>
        </div>
      )}

      {visible?.length === 0 && (
        <div className="glass flex flex-col items-center gap-3 px-6 py-14 text-center">
          <Heart className="h-8 w-8 text-rose-300/70" />
          <p className="text-base font-medium text-white">Nothing saved yet</p>
          <p className="max-w-sm text-sm text-zinc-400">Browse events and tap the heart on anything you like the look of.</p>
          <Link href="/" className="btn-primary mt-1">
            Browse events
          </Link>
        </div>
      )}

      {upcoming.length > 0 && (
        <div className="grid gap-5 md:grid-cols-2 xl:grid-cols-3">
          {upcoming.map((event, i) => (
            <EventCard key={event.id} event={event} index={i} />
          ))}
        </div>
      )}

      {past.length > 0 && (
        <section className="space-y-3">
          <h2 className="text-lg font-semibold text-zinc-300">Already happened</h2>
          <div className="grid gap-5 opacity-60 md:grid-cols-2 xl:grid-cols-3">
            {past.map((event, i) => (
              <EventCard key={event.id} event={event} index={i} />
            ))}
          </div>
        </section>
      )}
    </div>
  );
}
