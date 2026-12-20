"use client";

import { Suspense, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { motion } from "framer-motion";
import { Activity, Database, KeyRound, SearchX, ShieldCheck, Zap } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import type { EventCategory, EventFilters as ApiFilters, EventSort, EventSummary, FilterOptions } from "@/lib/types";
import { CATEGORY_STYLES } from "@/lib/format";
import { rangeFor, WHEN_OPTIONS, type WhenOption } from "@/lib/dateRanges";
import { DemoBanner } from "@/components/DemoBanner";
import { EventCard, EventCardSkeleton } from "@/components/EventCard";
import { EMPTY_FILTERS, EventFilters, type FilterState } from "@/components/EventFilters";

const CITY_STORAGE_KEY = "stagepass.city";

/** Reads the filters out of the page URL, ignoring anything unrecognised (URLs can be typed by hand). */
function filtersFromUrl(params: URLSearchParams): FilterState {
  const category = (params.get("category") ?? "").toUpperCase();
  const when = params.get("when") ?? "any";
  const sort = params.get("sort") ?? "date";
  const price = params.get("price") ?? "";
  return {
    city: params.get("city") ?? "",
    category: category in CATEGORY_STYLES ? (category as EventCategory) : "",
    q: params.get("q") ?? "",
    when: WHEN_OPTIONS.some((o) => o.value === when) ? (when as WhenOption) : "any",
    price: /^\d+$/.test(price) ? price : "",
    sort: ["date", "price", "popular"].includes(sort) ? (sort as EventSort) : "date",
  };
}

/** The reverse: only non-default values go in the URL, so a plain visit stays a plain "/". */
function filtersToQuery(f: FilterState): string {
  const params = new URLSearchParams();
  if (f.city) params.set("city", f.city);
  if (f.category) params.set("category", f.category.toLowerCase());
  if (f.q.trim()) params.set("q", f.q.trim());
  if (f.when !== "any") params.set("when", f.when);
  if (f.price) params.set("price", f.price);
  if (f.sort !== "date") params.set("sort", f.sort);
  return params.toString();
}

function toApiFilters(f: FilterState): ApiFilters {
  return {
    city: f.city || undefined,
    category: f.category || undefined,
    q: f.q.trim() || undefined,
    ...rangeFor(f.when),
    maxPrice: f.price ? Number(f.price) : undefined,
    sort: f.sort,
  };
}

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
  // useSearchParams needs a Suspense boundary so Next.js can still pre-render the rest of the page.
  return (
    <Suspense fallback={null}>
      <Home />
    </Suspense>
  );
}

function Home() {
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const queryString = searchParams.toString();
  // The URL is the single source of truth for filters, so a filtered page can be bookmarked or shared.
  const filters = useMemo(() => filtersFromUrl(new URLSearchParams(queryString)), [queryString]);

  const [events, setEvents] = useState<EventSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [options, setOptions] = useState<FilterOptions | null>(null);

  const setFilters = useCallback(
    (next: FilterState) => {
      if (next.city !== filters.city) {
        if (next.city) localStorage.setItem(CITY_STORAGE_KEY, next.city);
        else localStorage.removeItem(CITY_STORAGE_KEY);
      }
      const qs = filtersToQuery(next);
      router.replace(qs ? `${pathname}?${qs}` : pathname, { scroll: false });
    },
    [filters.city, pathname, router],
  );

  // Like District, remember the visitor's city: a plain visit to "/" opens on the city they picked last time.
  useEffect(() => {
    if (queryString) return;
    const saved = localStorage.getItem(CITY_STORAGE_KEY);
    if (saved) router.replace(`${pathname}?${new URLSearchParams({ city: saved })}`, { scroll: false });
    // Only on first load.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    api.filterOptions().then(setOptions).catch(() => setOptions(null));
  }, []);

  /**
   * Every request gets a number. If the filters change while a request is still on its way, its (now out-of-date)
   * answer is ignored when it arrives, so a slow old response can never overwrite the results of a newer one.
   */
  const requestSeq = useRef(0);
  const load = useCallback(async () => {
    const seq = ++requestSeq.current;
    try {
      const result = await api.listEvents(toApiFilters(filters));
      if (seq !== requestSeq.current) return;
      setEvents(result);
      setError(null);
    } catch (err) {
      if (seq !== requestSeq.current) return;
      setError(err instanceof ApiError ? err.message : "Failed to load events");
    }
  }, [filters]);

  useEffect(() => {
    void load();
    const id = window.setInterval(() => void load(), 5000);
    return () => window.clearInterval(id);
  }, [load]);

  const filtered = filtersToQuery({ ...filters, sort: "date" }) !== "";
  const heading = [
    filters.category ? CATEGORY_STYLES[filters.category].label : "Upcoming events",
    filters.city ? `in ${filters.city}` : "",
  ]
    .filter(Boolean)
    .join(" ");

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

      <section className="space-y-5">
        <div className="flex items-end justify-between">
          <div>
            <p className="label-caps">On sale now</p>
            <h2 className="mt-1 text-2xl font-semibold tracking-tight text-white">{heading}</h2>
          </div>
          <p className="hidden text-xs text-zinc-500 sm:block">
            {events ? `${events.length} ${events.length === 1 ? "event" : "events"} · ` : ""}availability refreshes every 5s
          </p>
        </div>

        <EventFilters value={filters} options={options} onChange={setFilters} />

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
        {events?.length === 0 && (
          <div className="glass flex flex-col items-center gap-3 px-6 py-14 text-center">
            <SearchX className="h-8 w-8 text-zinc-500" />
            <p className="text-base font-medium text-white">
              {filtered ? "No events match these filters" : "No upcoming events yet"}
            </p>
            {filtered && (
              <>
                <p className="max-w-sm text-sm text-zinc-400">Try another city or date, or clear the filters to see everything.</p>
                <button onClick={() => setFilters(EMPTY_FILTERS)} className="btn-primary mt-1">
                  Clear filters
                </button>
              </>
            )}
          </div>
        )}
      </section>
    </div>
  );
}
