"use client";

import { useEffect, useState } from "react";

/** Milliseconds remaining until `target` (ISO string), corrected by the server clock offset. */
export function useCountdown(target: string | null | undefined, clockOffsetMs = 0): number | null {
  const compute = () => (target ? new Date(target).getTime() - (Date.now() + clockOffsetMs) : null);
  const [remaining, setRemaining] = useState<number | null>(compute);

  useEffect(() => {
    setRemaining(compute());
    if (!target) return;
    const id = window.setInterval(() => setRemaining(compute()), 250);
    return () => window.clearInterval(id);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [target, clockOffsetMs]);

  return remaining;
}
