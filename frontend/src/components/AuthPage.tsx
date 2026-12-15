"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { motion } from "framer-motion";
import { Loader2, ShieldCheck, Ticket, Undo2 } from "lucide-react";
import { AuthForm, type AuthMode } from "./AuthForm";
import { useAuth } from "./AuthProvider";
import { useToast } from "./Toast";

/** Only allow same-site relative paths as the post-login destination. */
function safeNext(next: string | null): string {
  return next && next.startsWith("/") && !next.startsWith("//") ? next : "/";
}

export function AuthPage({ initialMode }: { initialMode: AuthMode }) {
  const router = useRouter();
  const params = useSearchParams();
  const next = safeNext(params.get("next"));
  const { status } = useAuth();
  const toast = useToast();
  const [mode, setMode] = useState<AuthMode>(initialMode);
  const [justSignedIn, setJustSignedIn] = useState(false);

  useEffect(() => {
    if (status === "authenticated" && !justSignedIn) router.replace(next);
  }, [status, justSignedIn, next, router]);

  const changeMode = (m: AuthMode) => {
    setMode(m);
    const qs = params.toString();
    window.history.replaceState(null, "", `/${m === "login" ? "login" : "signup"}${qs ? `?${qs}` : ""}`);
  };

  if (status === "loading" || (status === "authenticated" && !justSignedIn)) {
    return (
      <div className="grid h-96 place-items-center text-zinc-500">
        <Loader2 className="h-6 w-6 animate-spin" />
      </div>
    );
  }

  return (
    <div className="mx-auto grid max-w-5xl items-center gap-10 py-6 lg:grid-cols-2 lg:py-12">
      <motion.div initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }} className="hidden lg:block">
        <p className="label-caps">Your tickets, one place</p>
        <h1 className="mt-3 text-4xl font-semibold tracking-tight text-white">
          {mode === "login" ? "Welcome back." : "Join StagePass."}
          <span className="block text-gradient">Grab the best seats first.</span>
        </h1>
        <ul className="mt-8 space-y-4 text-sm text-zinc-300">
          <li className="flex gap-3">
            <Ticket className="mt-0.5 h-5 w-5 shrink-0 text-emerald-400" />
            Every ticket you book is saved to My bookings, ready to show at the gate.
          </li>
          <li className="flex gap-3">
            <Undo2 className="mt-0.5 h-5 w-5 shrink-0 text-indigo-300" />
            Plans changed? Cancel up to 2 hours before the show and the seats go back on sale.
          </li>
          <li className="flex gap-3">
            <ShieldCheck className="mt-0.5 h-5 w-5 shrink-0 text-amber-300" />
            Passwords are stored as salted BCrypt hashes, never in plain text.
          </li>
        </ul>
      </motion.div>

      <motion.div initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} className="glass-strong w-full p-6 sm:p-8">
        <h2 className="text-xl font-semibold tracking-tight text-white">
          {mode === "login" ? "Sign in to your account" : "Create your account"}
        </h2>
        <p className="mb-6 mt-1 text-sm text-zinc-400">
          {mode === "login" ? "Use the email you booked with." : "It takes less than a minute."}
        </p>
        <AuthForm
          mode={mode}
          onModeChange={changeMode}
          onSuccess={(user, m) => {
            setJustSignedIn(true);
            toast.show("success", m === "signup" ? `Welcome, ${user.fullName.split(" ")[0]}!` : "Signed in", user.email);
            router.replace(next);
          }}
        />
        <p className="mt-6 text-center text-xs text-zinc-500">
          <Link href="/" className="hover:text-zinc-300">
            ← Back to events
          </Link>
        </p>
      </motion.div>
    </div>
  );
}
