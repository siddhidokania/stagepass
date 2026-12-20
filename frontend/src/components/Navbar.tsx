"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { AnimatePresence, motion } from "framer-motion";
import { BookOpenText, ChevronDown, Heart, LogIn, LogOut, Ticket, TicketCheck, UserRound } from "lucide-react";
import { API_URL } from "@/lib/config";
import { useAuth } from "./AuthProvider";
import { useToast } from "./Toast";

function initials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  return ((parts[0]?.[0] ?? "") + (parts.length > 1 ? parts[parts.length - 1][0] : "")).toUpperCase() || "?";
}

export function Navbar() {
  const { status, user, logout } = useAuth();
  const pathname = usePathname();
  const router = useRouter();
  const toast = useToast();
  const [menuOpen, setMenuOpen] = useState(false);
  const menuRef = useRef<HTMLDivElement>(null);

  useEffect(() => setMenuOpen(false), [pathname]);

  useEffect(() => {
    if (!menuOpen) return;
    const onClick = (e: MouseEvent) => {
      if (menuRef.current && !menuRef.current.contains(e.target as Node)) setMenuOpen(false);
    };
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && setMenuOpen(false);
    document.addEventListener("mousedown", onClick);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("mousedown", onClick);
      document.removeEventListener("keydown", onKey);
    };
  }, [menuOpen]);

  const signOut = () => {
    logout();
    setMenuOpen(false);
    toast.show("info", "Signed out", "See you at the next show.");
    if (pathname?.startsWith("/my-bookings") || pathname?.startsWith("/saved") || pathname?.startsWith("/profile") || pathname?.startsWith("/bookings")) {
      router.push("/");
    }
  };

  const navLink = (href: string, label: string) => (
    <Link
      href={href}
      className={`hidden rounded-lg px-3 py-2 transition sm:block ${
        pathname === href ? "text-white" : "text-zinc-400 hover:text-white"
      }`}
    >
      {label}
    </Link>
  );

  return (
    <header className="no-print sticky top-0 z-40 border-b border-white/[0.06] bg-ink-950/70 backdrop-blur-xl">
      <div className="mx-auto flex h-16 max-w-7xl items-center justify-between px-4 sm:px-6 lg:px-8">
        <Link href="/" className="group flex items-center gap-2.5">
          <span className="grid h-9 w-9 place-items-center rounded-xl bg-gradient-to-br from-emerald-400 via-indigo-400 to-fuchsia-400 shadow-glow-emerald transition group-hover:scale-105">
            <Ticket className="h-5 w-5 text-ink-950" strokeWidth={2.5} />
          </span>
          <span className="text-lg font-semibold tracking-tight text-white">
            Stage<span className="text-emerald-400">Pass</span>
          </span>
        </Link>
        <nav className="flex items-center gap-1 text-sm sm:gap-2">
          {navLink("/", "Events")}
          {status === "authenticated" && navLink("/saved", "Saved")}
          {status === "authenticated" && navLink("/my-bookings", "My bookings")}
          <a
            href={`${API_URL}/swagger-ui.html`}
            target="_blank"
            rel="noreferrer"
            className="hidden items-center gap-1.5 rounded-lg px-3 py-2 text-zinc-400 transition hover:text-white md:flex"
          >
            <BookOpenText className="h-4 w-4" />
            API Docs
          </a>

          {status === "loading" && <div className="ml-1 h-9 w-24 animate-pulse rounded-xl bg-white/[0.05]" aria-hidden />}

          {status === "anonymous" && (
            <Link
              href={pathname && pathname !== "/login" && pathname !== "/signup" ? `/login?next=${encodeURIComponent(pathname)}` : "/login"}
              className="btn-primary ml-1 px-4 py-2"
            >
              <LogIn className="h-4 w-4" /> Sign in
            </Link>
          )}

          {status === "authenticated" && user && (
            <div className="relative ml-1" ref={menuRef}>
              <button
                onClick={() => setMenuOpen((v) => !v)}
                className="flex items-center gap-2 rounded-xl border border-white/10 bg-white/[0.03] py-1.5 pl-1.5 pr-2.5 transition hover:border-white/20 hover:bg-white/[0.06]"
                aria-haspopup="menu"
                aria-expanded={menuOpen}
              >
                <span className="grid h-7 w-7 place-items-center rounded-lg bg-gradient-to-br from-emerald-400 to-indigo-400 text-xs font-bold text-ink-950">
                  {initials(user.fullName)}
                </span>
                <span className="hidden max-w-[120px] truncate text-zinc-200 sm:block">{user.fullName.split(" ")[0]}</span>
                <ChevronDown className={`h-4 w-4 text-zinc-500 transition ${menuOpen ? "rotate-180" : ""}`} />
              </button>
              <AnimatePresence>
                {menuOpen && (
                  <motion.div
                    role="menu"
                    initial={{ opacity: 0, y: -6, scale: 0.98 }}
                    animate={{ opacity: 1, y: 0, scale: 1 }}
                    exit={{ opacity: 0, y: -6, scale: 0.98 }}
                    transition={{ duration: 0.12 }}
                    className="glass-strong absolute right-0 mt-2 w-60 overflow-hidden p-1.5"
                  >
                    <div className="border-b border-white/[0.06] px-3 pb-2.5 pt-2">
                      <p className="truncate text-sm font-semibold text-white">{user.fullName}</p>
                      <p className="truncate text-xs text-zinc-500">{user.email}</p>
                    </div>
                    <MenuLink href="/my-bookings" icon={<TicketCheck className="h-4 w-4" />} label="My bookings" />
                    <MenuLink href="/saved" icon={<Heart className="h-4 w-4" />} label="Saved events" />
                    <MenuLink href="/profile" icon={<UserRound className="h-4 w-4" />} label="Profile & settings" />
                    <button
                      role="menuitem"
                      onClick={signOut}
                      className="flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-left text-sm text-rose-300 transition hover:bg-rose-500/10"
                    >
                      <LogOut className="h-4 w-4" /> Sign out
                    </button>
                  </motion.div>
                )}
              </AnimatePresence>
            </div>
          )}
        </nav>
      </div>
    </header>
  );
}

function MenuLink({ href, icon, label }: { href: string; icon: React.ReactNode; label: string }) {
  return (
    <Link
      role="menuitem"
      href={href}
      className="flex items-center gap-2.5 rounded-lg px-3 py-2 text-sm text-zinc-200 transition hover:bg-white/[0.06]"
    >
      <span className="text-zinc-400">{icon}</span> {label}
    </Link>
  );
}
