"use client";

import { useState } from "react";
import { Eye, EyeOff, Loader2, Lock, LogIn, Mail, Phone, User, UserPlus } from "lucide-react";
import { errorMessage } from "@/lib/api";
import type { UserProfile } from "@/lib/types";
import { useAuth } from "./AuthProvider";

export type AuthMode = "login" | "signup";

interface AuthFormProps {
  mode: AuthMode;
  onModeChange: (mode: AuthMode) => void;
  onSuccess: (user: UserProfile, mode: AuthMode) => void;
  /** Smaller spacing for use inside the checkout dialog. */
  compact?: boolean;
}

const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const PHONE_RE = /^\+?[0-9 ()-]{7,20}$/;

export function AuthForm({ mode, onModeChange, onSuccess, compact = false }: AuthFormProps) {
  const { login, signup } = useAuth();
  const [fullName, setFullName] = useState("");
  const [email, setEmail] = useState("");
  const [phone, setPhone] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [touched, setTouched] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const isSignup = mode === "signup";
  const errors = {
    fullName: isSignup && fullName.trim().length < 2 ? "Please enter your full name" : null,
    email: !EMAIL_RE.test(email.trim()) ? "Please enter a valid email" : null,
    phone: isSignup && phone.trim() && !PHONE_RE.test(phone.trim()) ? "Please enter a valid phone number" : null,
    password: isSignup
      ? password.length < 8
        ? "Use at least 8 characters"
        : !/[A-Za-z]/.test(password) || !/\d/.test(password)
          ? "Include at least one letter and one number"
          : null
      : password.length === 0
        ? "Please enter your password"
        : null,
  };
  const valid = !Object.values(errors).some(Boolean);
  const show = (key: keyof typeof errors) => (touched ? errors[key] : null);

  const switchMode = (next: AuthMode) => {
    setError(null);
    setTouched(false);
    onModeChange(next);
  };

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (!valid) return;
    setSubmitting(true);
    setError(null);
    try {
      const user = isSignup
        ? await signup({
            fullName: fullName.trim(),
            email: email.trim(),
            password,
            phone: phone.trim() || undefined,
          })
        : await login(email.trim(), password);
      onSuccess(user, mode);
    } catch (err) {
      setError(errorMessage(err, isSignup ? "Could not create your account." : "Could not sign you in."));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <form onSubmit={submit} noValidate className={compact ? "space-y-3" : "space-y-4"}>
      <div className="grid grid-cols-2 gap-1 rounded-xl border border-white/[0.07] bg-black/20 p-1 text-sm">
        {(["login", "signup"] as const).map((m) => (
          <button
            key={m}
            type="button"
            onClick={() => switchMode(m)}
            className={`rounded-lg px-3 py-2 font-medium transition ${
              mode === m ? "bg-white/[0.08] text-white" : "text-zinc-400 hover:text-zinc-200"
            }`}
            aria-pressed={mode === m}
          >
            {m === "login" ? "Sign in" : "Create account"}
          </button>
        ))}
      </div>

      {isSignup && (
        <Field icon={<User className="h-3.5 w-3.5" />} label="Full name" error={show("fullName")}>
          <input
            className="input"
            value={fullName}
            onChange={(e) => setFullName(e.target.value)}
            placeholder="Asha Rao"
            autoComplete="name"
            maxLength={120}
            aria-invalid={Boolean(show("fullName"))}
          />
        </Field>
      )}

      <Field icon={<Mail className="h-3.5 w-3.5" />} label="Email" error={show("email")}>
        <input
          className="input"
          type="email"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          placeholder="asha@example.com"
          autoComplete="email"
          maxLength={255}
          aria-invalid={Boolean(show("email"))}
        />
      </Field>

      {isSignup && (
        <Field icon={<Phone className="h-3.5 w-3.5" />} label="Mobile number (optional)" error={show("phone")}>
          <input
            className="input"
            type="tel"
            value={phone}
            onChange={(e) => setPhone(e.target.value)}
            placeholder="+91 98765 43210"
            autoComplete="tel"
            maxLength={20}
            aria-invalid={Boolean(show("phone"))}
          />
        </Field>
      )}

      <Field icon={<Lock className="h-3.5 w-3.5" />} label="Password" error={show("password")}>
        <div className="relative">
          <input
            className="input pr-11"
            type={showPassword ? "text" : "password"}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            placeholder={isSignup ? "At least 8 characters, with a number" : "Your password"}
            autoComplete={isSignup ? "new-password" : "current-password"}
            maxLength={72}
            aria-invalid={Boolean(show("password"))}
          />
          <button
            type="button"
            onClick={() => setShowPassword((v) => !v)}
            className="absolute inset-y-0 right-0 grid w-11 place-items-center text-zinc-500 transition hover:text-zinc-200"
            aria-label={showPassword ? "Hide password" : "Show password"}
          >
            {showPassword ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
          </button>
        </div>
      </Field>

      {error && (
        <div role="alert" className="rounded-xl border border-rose-400/25 bg-rose-500/10 px-3 py-2.5 text-sm text-rose-200">
          {error}
        </div>
      )}

      <button type="submit" className="btn-primary w-full py-3" disabled={submitting}>
        {submitting ? (
          <Loader2 className="h-5 w-5 animate-spin" />
        ) : isSignup ? (
          <UserPlus className="h-5 w-5" />
        ) : (
          <LogIn className="h-5 w-5" />
        )}
        {submitting ? "Please wait…" : isSignup ? "Create account" : "Sign in"}
      </button>

      <p className="text-center text-xs text-zinc-500">
        {isSignup ? "Already have an account? " : "New to StagePass? "}
        <button
          type="button"
          onClick={() => switchMode(isSignup ? "login" : "signup")}
          className="font-medium text-emerald-300 hover:text-emerald-200"
        >
          {isSignup ? "Sign in" : "Create an account"}
        </button>
      </p>
    </form>
  );
}

function Field({
  icon,
  label,
  error,
  children,
}: {
  icon: React.ReactNode;
  label: string;
  error: string | null;
  children: React.ReactNode;
}) {
  return (
    <label className="block">
      <span className="mb-1.5 flex items-center gap-1.5 text-xs font-medium text-zinc-400">
        {icon} {label}
      </span>
      {children}
      {error && <span className="mt-1 block text-xs text-rose-300">{error}</span>}
    </label>
  );
}
