/**
 * Turns friendly date choices ("This weekend") into the from/to instants the API expects.
 *
 * All events are in India, so "today" means today in IST, wherever the visitor's computer is. IST is always
 * UTC+05:30 (India has no daylight saving), so we can shift by a fixed offset and use the UTC date functions.
 */
export type WhenOption = "any" | "today" | "tomorrow" | "weekend" | "week" | "month";

export const WHEN_OPTIONS: { value: WhenOption; label: string }[] = [
  { value: "any", label: "Any date" },
  { value: "today", label: "Today" },
  { value: "tomorrow", label: "Tomorrow" },
  { value: "weekend", label: "This weekend" },
  { value: "week", label: "Next 7 days" },
  { value: "month", label: "Next 30 days" },
];

const IST_OFFSET_MS = (5 * 60 + 30) * 60 * 1000;

/** Midnight IST, `days` days from today (0 = the midnight that started today). */
function istMidnight(days: number, now: number): Date {
  const ist = new Date(now + IST_OFFSET_MS); // UTC getters on this object read the IST wall clock
  const midnightAsUtc = Date.UTC(ist.getUTCFullYear(), ist.getUTCMonth(), ist.getUTCDate() + days);
  return new Date(midnightAsUtc - IST_OFFSET_MS);
}

/** `from` is left out when it would be "now", because the API already hides past events. */
export function rangeFor(when: WhenOption, now = Date.now()): { from?: string; to?: string } {
  switch (when) {
    case "today":
      return { to: istMidnight(1, now).toISOString() };
    case "tomorrow":
      return { from: istMidnight(1, now).toISOString(), to: istMidnight(2, now).toISOString() };
    case "weekend": {
      const dayOfWeek = new Date(now + IST_OFFSET_MS).getUTCDay(); // 0 = Sunday … 6 = Saturday
      if (dayOfWeek === 0) return { to: istMidnight(1, now).toISOString() }; // rest of Sunday
      if (dayOfWeek === 6) return { to: istMidnight(2, now).toISOString() }; // rest of Saturday + Sunday
      const toSaturday = 6 - dayOfWeek;
      return { from: istMidnight(toSaturday, now).toISOString(), to: istMidnight(toSaturday + 2, now).toISOString() };
    }
    case "week":
      return { to: istMidnight(8, now).toISOString() };
    case "month":
      return { to: istMidnight(31, now).toISOString() };
    default:
      return {};
  }
}
