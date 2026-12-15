"use client";

import { useCallback, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import type { BookingResponse } from "@/lib/types";
import { useToast } from "@/components/Toast";

/** Shared cancel flow: asks for confirmation, calls the API, reports the outcome. */
export function useCancelBooking(onCancelled: (booking: BookingResponse) => void) {
  const toast = useToast();
  const [target, setTarget] = useState<BookingResponse | null>(null);
  const [busy, setBusy] = useState(false);

  const confirm = useCallback(async () => {
    if (!target) return;
    setBusy(true);
    try {
      const updated = await api.cancelBooking(target.bookingReference);
      try {
        window.sessionStorage.setItem(`stagepass.booking.${updated.bookingReference}`, JSON.stringify(updated));
      } catch {
        /* cache is optional */
      }
      onCancelled(updated);
      toast.show("success", "Booking cancelled", `${updated.seats.length} seat(s) are back on sale.`);
      setTarget(null);
    } catch (err) {
      toast.show("error", "Could not cancel", errorMessage(err));
    } finally {
      setBusy(false);
    }
  }, [target, onCancelled, toast]);

  return {
    target,
    busy,
    ask: setTarget,
    dismiss: useCallback(() => setTarget(null), []),
    confirm,
  };
}
