"use client";

import { motion } from "framer-motion";
import { Heart } from "lucide-react";
import { useWishlist } from "./WishlistProvider";

/** The heart toggle on event cards and the event page. */
export function WishlistButton({
  eventId,
  title,
  className = "",
  size = "md",
}: {
  eventId: string;
  title?: string;
  className?: string;
  size?: "sm" | "md";
}) {
  const { isSaved, toggle } = useWishlist();
  const saved = isSaved(eventId);
  const box = size === "sm" ? "h-8 w-8" : "h-10 w-10";
  const icon = size === "sm" ? "h-4 w-4" : "h-5 w-5";

  return (
    <motion.button
      type="button"
      whileTap={{ scale: 0.85 }}
      onClick={(e) => {
        // The heart sits on top of a clickable card: don't let the click open the event as well.
        e.preventDefault();
        e.stopPropagation();
        void toggle(eventId, title);
      }}
      aria-pressed={saved}
      aria-label={saved ? "Remove from saved events" : "Save event"}
      title={saved ? "Saved: tap to remove" : "Save for later"}
      className={`grid ${box} place-items-center rounded-full border backdrop-blur-md transition ${
        saved
          ? "border-rose-300/40 bg-rose-500/25 text-rose-300"
          : "border-white/15 bg-black/35 text-white/80 hover:text-white"
      } ${className}`}
    >
      <Heart className={`${icon} transition ${saved ? "fill-current" : ""}`} />
    </motion.button>
  );
}
