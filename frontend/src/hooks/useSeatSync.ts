"use client";

import { Client, type IMessage } from "@stomp/stompjs";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { POLL_INTERVAL_MS, WS_URL } from "@/lib/config";
import type { EventSummary, SeatUpdateMessage, SeatView } from "@/lib/types";

export type SyncMode = "connecting" | "live" | "polling";

interface SeatSyncState {
  event: EventSummary | null;
  seats: SeatView[];
  mode: SyncMode;
  loading: boolean;
  error: string | null;
  notFound: boolean;
  /** serverTime - clientTime in ms, used so countdowns match the backend clock. */
  clockOffsetMs: number;
  lastSyncAt: number | null;
}

/**
 * Keeps the seat map in sync with the backend:
 *  - STOMP over WebSocket on /topic/events/{eventId}/seats for instant HELD / AVAILABLE / BOOKED pushes
 *  - automatic REST polling every 2s whenever the socket is down
 *  - local expiry of holds at their expiresAt so lapsed holds free up even without a push
 */
interface SeatSyncOptions {
  /** Called when holds owned by this tab lapse at their expiresAt. */
  onOwnHoldsExpired?: (count: number) => void;
}

export function useSeatSync(eventId: string, sessionId: string, options: SeatSyncOptions = {}) {
  const optionsRef = useRef(options);
  optionsRef.current = options;
  const [state, setState] = useState<SeatSyncState>({
    event: null,
    seats: [],
    mode: "connecting",
    loading: true,
    error: null,
    notFound: false,
    clockOffsetMs: 0,
    lastSyncAt: null,
  });

  /** Seats this tab owns (or is in the middle of acquiring). Lets WS HELD pushes be attributed correctly. */
  const mineRef = useRef<Set<string>>(new Set());
  const modeRef = useRef<SyncMode>("connecting");

  const setMode = useCallback((mode: SyncMode) => {
    modeRef.current = mode;
    setState((s) => (s.mode === mode ? s : { ...s, mode }));
  }, []);

  const refresh = useCallback(async () => {
    if (!eventId || !sessionId) return;
    try {
      const requestedAt = Date.now();
      const map = await api.getSeatMap(eventId, sessionId);
      const receivedAt = Date.now();
      const offset = new Date(map.serverTime).getTime() - (requestedAt + receivedAt) / 2;
      const mine = new Set<string>();
      map.seats.forEach((seat) => {
        if (seat.status === "HELD" && seat.heldByYou) mine.add(seat.id);
      });
      mineRef.current = mine;
      setState((s) => ({
        ...s,
        event: map.event,
        seats: map.seats,
        loading: false,
        error: null,
        notFound: false,
        clockOffsetMs: offset,
        lastSyncAt: receivedAt,
      }));
    } catch (err) {
      const apiErr = err instanceof ApiError ? err : null;
      setState((s) => ({
        ...s,
        loading: false,
        notFound: apiErr?.status === 404,
        error: apiErr?.message ?? "Failed to load seats",
      }));
    }
  }, [eventId, sessionId]);

  const applyMessage = useCallback((message: SeatUpdateMessage) => {
    const updates = new Map(message.updates.map((u) => [u.seatId, u]));
    // An AVAILABLE push for a seat we still own means our hold lapsed in Redis (we unmark before releasing).
    const lapsed = message.updates.filter((u) => u.status === "AVAILABLE" && mineRef.current.has(u.seatId));
    if (lapsed.length > 0) {
      lapsed.forEach((u) => mineRef.current.delete(u.seatId));
      optionsRef.current.onOwnHoldsExpired?.(lapsed.length);
    }
    setState((s) => {
      let heldDelta = 0;
      let availableDelta = 0;
      let bookedDelta = 0;
      const seats = s.seats.map((seat) => {
        const update = updates.get(seat.id);
        if (!update) return seat;
        if (update.status !== "HELD") mineRef.current.delete(seat.id);
        const next: SeatView = {
          ...seat,
          status: update.status,
          expiresAt: update.status === "HELD" ? update.expiresAt : undefined,
          heldByYou: update.status === "HELD" && mineRef.current.has(seat.id),
        };
        if (seat.status !== next.status) {
          heldDelta += (next.status === "HELD" ? 1 : 0) - (seat.status === "HELD" ? 1 : 0);
          availableDelta += (next.status === "AVAILABLE" ? 1 : 0) - (seat.status === "AVAILABLE" ? 1 : 0);
          bookedDelta += (next.status === "BOOKED" ? 1 : 0) - (seat.status === "BOOKED" ? 1 : 0);
        }
        return next;
      });
      const event = s.event
        ? {
            ...s.event,
            heldSeats: s.event.heldSeats + heldDelta,
            availableSeats: s.event.availableSeats + availableDelta,
            bookedSeats: s.event.bookedSeats + bookedDelta,
          }
        : s.event;
      return { ...s, seats, event, lastSyncAt: Date.now() };
    });
  }, []);

  /** Optimistically mark seats as this tab's own (call before / after a successful hold). */
  const markMine = useCallback((seatIds: string[], expiresAt?: string) => {
    seatIds.forEach((id) => mineRef.current.add(id));
    if (!expiresAt) return;
    const ids = new Set(seatIds);
    setState((s) => ({
      ...s,
      seats: s.seats.map((seat) =>
        ids.has(seat.id) ? { ...seat, status: "HELD", heldByYou: true, expiresAt } : seat,
      ),
    }));
  }, []);

  /** Forget ownership locally (after a release, a failed hold, or a booking). */
  const unmarkMine = useCallback((seatIds: string[], nextStatus?: SeatView["status"]) => {
    seatIds.forEach((id) => mineRef.current.delete(id));
    const ids = new Set(seatIds);
    setState((s) => ({
      ...s,
      seats: s.seats.map((seat) => {
        if (!ids.has(seat.id)) return seat;
        if (nextStatus) return { ...seat, status: nextStatus, heldByYou: false, expiresAt: undefined };
        return { ...seat, heldByYou: false };
      }),
    }));
  }, []);

  // Initial load.
  useEffect(() => {
    void refresh();
  }, [refresh]);

  // WebSocket (STOMP) subscription with auto-reconnect.
  useEffect(() => {
    if (!eventId || !sessionId) return;
    const client = new Client({
      brokerURL: WS_URL,
      reconnectDelay: 3000,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      debug: () => undefined,
    });
    client.onConnect = () => {
      setMode("live");
      client.subscribe(`/topic/events/${eventId}/seats`, (frame: IMessage) => {
        try {
          applyMessage(JSON.parse(frame.body) as SeatUpdateMessage);
        } catch {
          void refresh();
        }
      });
      // Catch up on anything that changed while we were disconnected.
      void refresh();
    };
    const fallBack = () => setMode("polling");
    client.onWebSocketClose = fallBack;
    client.onWebSocketError = fallBack;
    client.onStompError = fallBack;
    client.activate();

    // If the socket can't connect quickly, start polling right away.
    const connectTimeout = window.setTimeout(() => {
      if (modeRef.current === "connecting") setMode("polling");
    }, 4000);

    return () => {
      window.clearTimeout(connectTimeout);
      void client.deactivate();
    };
  }, [eventId, sessionId, applyMessage, refresh, setMode]);

  // Polling fallback every 2s while the socket is not live.
  useEffect(() => {
    if (state.mode === "live") return;
    const id = window.setInterval(() => void refresh(), POLL_INTERVAL_MS);
    return () => window.clearInterval(id);
  }, [state.mode, refresh]);

  // Locally expire holds at expiresAt (server key-expiry pushes also arrive when enabled).
  const seatsRef = useRef<SeatView[]>([]);
  seatsRef.current = state.seats;
  useEffect(() => {
    const id = window.setInterval(() => {
      const now = Date.now() + state.clockOffsetMs;
      const expired = seatsRef.current
        .filter((seat) => seat.status === "HELD" && seat.expiresAt && new Date(seat.expiresAt).getTime() <= now)
        .map((seat) => seat.id);
      if (expired.length === 0) return;
      const ownExpired = expired.filter((seatId) => mineRef.current.has(seatId)).length;
      if (ownExpired > 0) optionsRef.current.onOwnHoldsExpired?.(ownExpired);
      const ids = new Set(expired);
      expired.forEach((seatId) => mineRef.current.delete(seatId));
      setState((s) => ({
        ...s,
        seats: s.seats.map((seat) =>
          ids.has(seat.id) && seat.status === "HELD"
            ? { ...seat, status: "AVAILABLE" as const, heldByYou: false, expiresAt: undefined }
            : seat,
        ),
      }));
      window.setTimeout(() => void refresh(), 750);
    }, 1000);
    return () => window.clearInterval(id);
  }, [state.clockOffsetMs, refresh]);

  // Refresh when the tab becomes visible again.
  useEffect(() => {
    const onVisible = () => {
      if (document.visibilityState === "visible") void refresh();
    };
    document.addEventListener("visibilitychange", onVisible);
    return () => document.removeEventListener("visibilitychange", onVisible);
  }, [refresh]);

  const mySeats = useMemo(
    () => state.seats.filter((seat) => seat.status === "HELD" && seat.heldByYou),
    [state.seats],
  );

  return { ...state, mySeats, refresh, markMine, unmarkMine };
}
