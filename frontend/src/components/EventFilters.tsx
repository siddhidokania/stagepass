"use client";

import { useEffect, useState } from "react";
import { ArrowDownUp, MapPin, Search, X } from "lucide-react";
import type { EventCategory, EventSort, FilterOptions } from "@/lib/types";
import { CATEGORY_STYLES } from "@/lib/format";
import { WHEN_OPTIONS, type WhenOption } from "@/lib/dateRanges";

/** What the filter bar controls. This is exactly what gets written into the page URL. */
export interface FilterState {
  city: string;
  category: EventCategory | "";
  q: string;
  when: WhenOption;
  price: string;
  sort: EventSort;
}

export const EMPTY_FILTERS: FilterState = { city: "", category: "", q: "", when: "any", price: "", sort: "date" };

const PRICE_OPTIONS = [
  { value: "", label: "Any price" },
  { value: "500", label: "Under ₹500" },
  { value: "1000", label: "Under ₹1,000" },
  { value: "2000", label: "Under ₹2,000" },
];

const SORT_OPTIONS: { value: EventSort; label: string }[] = [
  { value: "date", label: "Soonest first" },
  { value: "price", label: "Cheapest first" },
  { value: "popular", label: "Most popular" },
];

interface Props {
  value: FilterState;
  options: FilterOptions | null;
  onChange: (next: FilterState) => void;
}

export function EventFilters({ value, options, onChange }: Props) {
  // The search box keeps its own text and only reports it after the user pauses typing for 300ms ("debouncing"),
  // so we send one request per search instead of one per keystroke.
  const [text, setText] = useState(value.q);
  useEffect(() => setText(value.q), [value.q]);
  useEffect(() => {
    if (text === value.q) return;
    const id = window.setTimeout(() => onChange({ ...value, q: text }), 300);
    return () => window.clearTimeout(id);
  }, [text, value, onChange]);

  const set = <K extends keyof FilterState>(key: K, v: FilterState[K]) => onChange({ ...value, [key]: v });

  const cities = options?.cities ?? [];
  // Keep a city chosen from an old link selectable even if it has no upcoming events right now.
  const cityChoices = value.city && !cities.some((c) => c.value.toLowerCase() === value.city.toLowerCase())
    ? [...cities, { value: value.city, label: value.city, count: 0 }]
    : cities;

  return (
    <div className="glass space-y-4 p-4">
      <div className="flex flex-col gap-3 md:flex-row">
        <label className="relative flex-1">
          <span className="sr-only">Search events</span>
          <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-zinc-500" />
          <input
            type="search"
            value={text}
            onChange={(e) => setText(e.target.value)}
            maxLength={100}
            placeholder="Search events, venues or cities"
            className="w-full rounded-xl border border-white/10 bg-white/[0.03] py-2.5 pl-9 pr-9 text-sm text-white placeholder:text-zinc-500 focus:border-emerald-400/50 focus:outline-none"
          />
          {text && (
            <button
              type="button"
              onClick={() => setText("")}
              className="absolute right-2 top-1/2 -translate-y-1/2 rounded-md p-1 text-zinc-500 hover:text-white"
              aria-label="Clear search"
            >
              <X className="h-4 w-4" />
            </button>
          )}
        </label>

        <label className="relative md:w-52">
          <span className="sr-only">City</span>
          <MapPin className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-emerald-400" />
          <select
            value={value.city}
            onChange={(e) => set("city", e.target.value)}
            className="w-full appearance-none rounded-xl border border-white/10 bg-ink-900 py-2.5 pl-9 pr-3 text-sm text-white focus:border-emerald-400/50 focus:outline-none"
          >
            <option value="">All cities</option>
            {cityChoices.map((c) => (
              <option key={c.value} value={c.value}>
                {c.label} ({c.count})
              </option>
            ))}
          </select>
        </label>

        <label className="relative md:w-48">
          <span className="sr-only">Sort by</span>
          <ArrowDownUp className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-zinc-500" />
          <select
            value={value.sort}
            onChange={(e) => set("sort", e.target.value as EventSort)}
            className="w-full appearance-none rounded-xl border border-white/10 bg-ink-900 py-2.5 pl-9 pr-3 text-sm text-white focus:border-emerald-400/50 focus:outline-none"
          >
            {SORT_OPTIONS.map((o) => (
              <option key={o.value} value={o.value}>
                {o.label}
              </option>
            ))}
          </select>
        </label>
      </div>

      <div className="flex flex-wrap gap-2" role="group" aria-label="Category">
        <Chip active={value.category === ""} onClick={() => set("category", "")}>
          All
        </Chip>
        {(Object.keys(CATEGORY_STYLES) as EventCategory[]).map((cat) => {
          const style = CATEGORY_STYLES[cat];
          const count = options?.categories.find((c) => c.value === cat)?.count;
          return (
            <Chip key={cat} active={value.category === cat} onClick={() => set("category", value.category === cat ? "" : cat)}>
              <style.icon className="h-3.5 w-3.5" />
              {style.label}
              {count !== undefined && <span className="text-[11px] opacity-60">{count}</span>}
            </Chip>
          );
        })}
      </div>

      <div className="flex flex-col gap-2 lg:flex-row lg:items-center lg:justify-between">
        <div className="flex flex-wrap gap-2" role="group" aria-label="Date">
          {WHEN_OPTIONS.map((o) => (
            <Chip key={o.value} small active={value.when === o.value} onClick={() => set("when", o.value)}>
              {o.label}
            </Chip>
          ))}
        </div>
        <div className="flex flex-wrap gap-2" role="group" aria-label="Price">
          {PRICE_OPTIONS.map((o) => (
            <Chip key={o.value || "any"} small active={value.price === o.value} onClick={() => set("price", o.value)}>
              {o.label}
            </Chip>
          ))}
        </div>
      </div>
    </div>
  );
}

function Chip({
  active,
  onClick,
  small,
  children,
}: {
  active: boolean;
  onClick: () => void;
  small?: boolean;
  children: React.ReactNode;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      aria-pressed={active}
      className={`inline-flex items-center gap-1.5 rounded-full border transition ${
        small ? "px-3 py-1 text-xs" : "px-3.5 py-1.5 text-sm"
      } ${
        active
          ? "border-emerald-300/50 bg-emerald-400/15 text-emerald-100"
          : "border-white/10 bg-white/[0.02] text-zinc-400 hover:border-white/20 hover:text-white"
      }`}
    >
      {children}
    </button>
  );
}
