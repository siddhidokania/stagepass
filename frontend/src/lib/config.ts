const trimSlash = (value: string) => value.replace(/\/+$/, "");

export const API_URL = trimSlash(process.env.NEXT_PUBLIC_API_URL ?? "http://localhost:8080");

export const WS_URL =
  process.env.NEXT_PUBLIC_WS_URL ?? `${API_URL.replace(/^http/, "ws")}/ws`;

/** Polling interval used whenever the WebSocket is not connected. */
export const POLL_INTERVAL_MS = 2000;

/** Client-side cap mirroring the backend's max seats per hold. */
export const MAX_SEATS = 10;
