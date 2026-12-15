"use client";

import { Radio, RefreshCw, Wifi } from "lucide-react";
import type { SyncMode } from "@/hooks/useSeatSync";

export function SyncBadge({ mode }: { mode: SyncMode }) {
  if (mode === "live") {
    return (
      <span className="inline-flex items-center gap-1.5 rounded-full border border-emerald-400/25 bg-emerald-400/10 px-2.5 py-1 text-xs font-medium text-emerald-300">
        <Wifi className="h-3.5 w-3.5" /> Live · WebSocket
      </span>
    );
  }
  if (mode === "polling") {
    return (
      <span className="inline-flex items-center gap-1.5 rounded-full border border-amber-400/25 bg-amber-400/10 px-2.5 py-1 text-xs font-medium text-amber-300">
        <RefreshCw className="h-3.5 w-3.5 animate-spin [animation-duration:2s]" /> Polling every 2s
      </span>
    );
  }
  return (
    <span className="inline-flex items-center gap-1.5 rounded-full border border-white/10 bg-white/5 px-2.5 py-1 text-xs font-medium text-zinc-400">
      <Radio className="h-3.5 w-3.5 animate-pulse" /> Connecting…
    </span>
  );
}
