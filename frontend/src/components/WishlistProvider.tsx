"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from "react";
import { usePathname, useRouter } from "next/navigation";
import { api, errorMessage } from "@/lib/api";
import { useAuth } from "./AuthProvider";
import { useToast } from "./Toast";

interface WishlistContextValue {
  /** IDs of the events the signed-in user saved. Empty when signed out. */
  savedIds: ReadonlySet<string>;
  isSaved: (eventId: string) => boolean;
  /** Saves or un-saves an event. Signed-out users are sent to the sign-in page first. */
  toggle: (eventId: string, title?: string) => Promise<void>;
}

const WishlistContext = createContext<WishlistContextValue | null>(null);

export function useWishlist(): WishlistContextValue {
  const ctx = useContext(WishlistContext);
  if (!ctx) throw new Error("useWishlist must be used inside <WishlistProvider>");
  return ctx;
}

/**
 * Keeps one shared copy of "which events have I saved?" so every heart on the page agrees.
 *
 * The heart flips immediately when tapped (an "optimistic update") and the request is sent in the background.
 * If the request fails, the heart flips back and a toast explains why. This makes the button feel instant even when
 * the server is slow.
 */
export function WishlistProvider({ children }: { children: React.ReactNode }) {
  const { status, user } = useAuth();
  const router = useRouter();
  const pathname = usePathname();
  const toast = useToast();
  const [savedIds, setSavedIds] = useState<ReadonlySet<string>>(new Set());
  /** Events with a request in flight, so a fast double-tap doesn't send two opposite requests at once. */
  const pending = useRef(new Set<string>());

  useEffect(() => {
    if (status !== "authenticated") {
      setSavedIds(new Set());
      return;
    }
    let cancelled = false;
    api
      .wishlistIds()
      .then((ids) => !cancelled && setSavedIds(new Set(ids)))
      .catch(() => !cancelled && setSavedIds(new Set()));
    return () => {
      cancelled = true;
    };
  }, [status, user?.id]);

  const isSaved = useCallback((eventId: string) => savedIds.has(eventId), [savedIds]);

  const toggle = useCallback(
    async (eventId: string, title?: string) => {
      if (status !== "authenticated") {
        toast.show("info", "Sign in to save events", "Your saved events follow you to any device.");
        router.push(`/login?next=${encodeURIComponent(pathname || "/")}`);
        return;
      }
      if (pending.current.has(eventId)) return;
      pending.current.add(eventId);

      const wasSaved = savedIds.has(eventId);
      const flip = (save: boolean) =>
        setSavedIds((prev) => {
          const next = new Set(prev);
          if (save) next.add(eventId);
          else next.delete(eventId);
          return next;
        });

      flip(!wasSaved);
      try {
        if (wasSaved) await api.unsaveEvent(eventId);
        else await api.saveEvent(eventId);
        if (!wasSaved) toast.show("success", "Saved", title ? `${title} is in your saved events.` : undefined);
      } catch (err) {
        flip(wasSaved);
        toast.show("error", "Couldn't update saved events", errorMessage(err));
      } finally {
        pending.current.delete(eventId);
      }
    },
    [status, savedIds, router, pathname, toast],
  );

  const value = useMemo(() => ({ savedIds, isSaved, toggle }), [savedIds, isSaved, toggle]);
  return <WishlistContext.Provider value={value}>{children}</WishlistContext.Provider>;
}
