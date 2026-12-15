"use client";

import { motion } from "framer-motion";

/** Curved, glowing stage drawn in SVG at the top of the seat map. */
export function Stage() {
  return (
    <div className="relative mx-auto w-full max-w-3xl select-none" aria-label="Stage / Screen">
      <motion.div
        className="absolute inset-x-10 -top-4 h-24 rounded-[100%] bg-emerald-400/20 blur-3xl"
        animate={{ opacity: [0.55, 0.9, 0.55] }}
        transition={{ duration: 4, repeat: Infinity, ease: "easeInOut" }}
      />
      <svg viewBox="0 0 800 110" className="relative w-full" role="img" aria-hidden>
        <defs>
          <linearGradient id="stageStroke" x1="0" x2="1" y1="0" y2="0">
            <stop offset="0%" stopColor="#10b981" stopOpacity="0" />
            <stop offset="20%" stopColor="#34d399" />
            <stop offset="50%" stopColor="#a5b4fc" />
            <stop offset="80%" stopColor="#c084fc" />
            <stop offset="100%" stopColor="#c084fc" stopOpacity="0" />
          </linearGradient>
          <linearGradient id="stageFill" x1="0" x2="0" y1="0" y2="1">
            <stop offset="0%" stopColor="#34d399" stopOpacity="0.22" />
            <stop offset="100%" stopColor="#34d399" stopOpacity="0" />
          </linearGradient>
          <filter id="stageGlow" x="-20%" y="-200%" width="140%" height="500%">
            <feGaussianBlur stdDeviation="6" result="blur" />
            <feMerge>
              <feMergeNode in="blur" />
              <feMergeNode in="SourceGraphic" />
            </feMerge>
          </filter>
        </defs>
        <path d="M40 78 Q400 -10 760 78 L760 110 L40 110 Z" fill="url(#stageFill)" />
        <path
          d="M40 78 Q400 -10 760 78"
          fill="none"
          stroke="url(#stageStroke)"
          strokeWidth="4"
          strokeLinecap="round"
          filter="url(#stageGlow)"
        />
      </svg>
      <p className="absolute inset-x-0 top-[46%] text-center font-mono text-[11px] font-semibold tracking-[0.5em] text-emerald-200/90">
        STAGE / SCREEN
      </p>
    </div>
  );
}
