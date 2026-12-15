"use client";

import { motion } from "framer-motion";
import { ExternalLink, MonitorSmartphone } from "lucide-react";

export function DemoBanner({ firstEventId }: { firstEventId?: string }) {
  const openDemoTabs = () => {
    if (!firstEventId) return;
    const url = `/events/${firstEventId}`;
    window.open(url, "_blank", "noopener");
    window.open(url, "_blank", "noopener");
  };

  return (
    <motion.div
      initial={{ opacity: 0, y: 8 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ delay: 0.25 }}
      className="relative overflow-hidden rounded-2xl border border-amber-400/20 bg-gradient-to-r from-amber-500/[0.08] via-fuchsia-500/[0.06] to-indigo-500/[0.08] p-4 sm:p-5"
    >
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex items-start gap-3">
          <span className="grid h-10 w-10 shrink-0 place-items-center rounded-xl bg-amber-400/15 text-amber-300">
            <MonitorSmartphone className="h-5 w-5" />
          </span>
          <div>
            <p className="font-semibold text-white">Open Multi-Tab Concurrency Demo</p>
            <p className="mt-0.5 text-sm text-zinc-400">
              Every browser tab is a separate buyer. Open the same event in two tabs side by side, pick a seat in
              one, and watch it lock instantly (pulsing amber) in the other. Try to grab it from both.
            </p>
          </div>
        </div>
        <button onClick={openDemoTabs} disabled={!firstEventId} className="btn-ghost shrink-0 border-amber-400/30 text-amber-200">
          Open 2 demo tabs <ExternalLink className="h-4 w-4" />
        </button>
      </div>
    </motion.div>
  );
}
