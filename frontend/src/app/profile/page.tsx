"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useMemo, useState } from "react";
import { KeyRound, Loader2, LogOut, Mail, Phone, Save, Ticket, User, Wallet } from "lucide-react";
import { api, errorMessage } from "@/lib/api";
import type { BookingResponse } from "@/lib/types";
import { formatPrice } from "@/lib/format";
import { useAuth, useRequireAuth } from "@/components/AuthProvider";
import { useToast } from "@/components/Toast";

const PHONE_RE = /^\+?[0-9 ()-]{7,20}$/;

export default function ProfilePage() {
  const user = useRequireAuth();
  const { setUser, logout } = useAuth();
  const toast = useToast();
  const router = useRouter();

  const [fullName, setFullName] = useState("");
  const [phone, setPhone] = useState("");
  const [saving, setSaving] = useState(false);
  const [profileError, setProfileError] = useState<string | null>(null);

  const [currentPassword, setCurrentPassword] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [changing, setChanging] = useState(false);
  const [passwordError, setPasswordError] = useState<string | null>(null);

  const [bookings, setBookings] = useState<BookingResponse[] | null>(null);

  useEffect(() => {
    if (!user) return;
    setFullName(user.fullName);
    setPhone(user.phone ?? "");
  }, [user]);

  useEffect(() => {
    if (user) api.myBookings().then(setBookings).catch(() => setBookings([]));
  }, [user]);

  const stats = useMemo(() => {
    const list = bookings ?? [];
    const confirmed = list.filter((b) => b.status === "CONFIRMED");
    const now = Date.now();
    return {
      upcoming: confirmed.filter((b) => new Date(b.eventDate).getTime() >= now).length,
      tickets: confirmed.reduce((n, b) => n + b.seats.length, 0),
      spent: confirmed.reduce((n, b) => n + b.totalAmount, 0),
    };
  }, [bookings]);

  if (!user) {
    return (
      <div className="grid h-96 place-items-center text-zinc-500">
        <Loader2 className="h-6 w-6 animate-spin" />
      </div>
    );
  }

  const dirty = fullName.trim() !== user.fullName || phone.trim() !== (user.phone ?? "");

  const saveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    if (fullName.trim().length < 2) return setProfileError("Please enter your full name");
    if (phone.trim() && !PHONE_RE.test(phone.trim())) return setProfileError("Please enter a valid phone number");
    setSaving(true);
    setProfileError(null);
    try {
      const updated = await api.updateProfile(fullName.trim(), phone.trim());
      setUser(updated);
      toast.show("success", "Profile updated");
    } catch (err) {
      setProfileError(errorMessage(err));
    } finally {
      setSaving(false);
    }
  };

  const savePassword = async (e: React.FormEvent) => {
    e.preventDefault();
    if (newPassword.length < 8 || !/[A-Za-z]/.test(newPassword) || !/\d/.test(newPassword)) {
      return setPasswordError("New password needs at least 8 characters, with a letter and a number");
    }
    if (newPassword !== confirmPassword) return setPasswordError("The new passwords don't match");
    setChanging(true);
    setPasswordError(null);
    try {
      await api.changePassword(currentPassword, newPassword);
      setCurrentPassword("");
      setNewPassword("");
      setConfirmPassword("");
      toast.show("success", "Password changed", "Use your new password next time you sign in.");
    } catch (err) {
      setPasswordError(errorMessage(err));
    } finally {
      setChanging(false);
    }
  };

  const memberSince = new Intl.DateTimeFormat("en-IN", { month: "long", year: "numeric" }).format(new Date(user.memberSince));

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <div className="glass flex flex-col gap-5 p-6 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex items-center gap-4">
          <span className="grid h-14 w-14 place-items-center rounded-2xl bg-gradient-to-br from-emerald-400 to-indigo-400 text-xl font-bold text-ink-950">
            {user.fullName.trim()[0]?.toUpperCase()}
          </span>
          <div>
            <h1 className="text-2xl font-semibold tracking-tight text-white">{user.fullName}</h1>
            <p className="text-sm text-zinc-400">
              {user.email} · Member since {memberSince}
            </p>
          </div>
        </div>
        <button
          onClick={() => {
            logout();
            toast.show("info", "Signed out");
            router.push("/");
          }}
          className="btn-ghost self-start sm:self-auto"
        >
          <LogOut className="h-4 w-4" /> Sign out
        </button>
      </div>

      <div className="grid gap-4 sm:grid-cols-3">
        <Stat icon={<Ticket className="h-4 w-4" />} label="Upcoming shows" value={bookings ? String(stats.upcoming) : "…"} />
        <Stat icon={<Ticket className="h-4 w-4" />} label="Active tickets" value={bookings ? String(stats.tickets) : "…"} />
        <Stat icon={<Wallet className="h-4 w-4" />} label="Confirmed spend" value={bookings ? formatPrice(stats.spent) : "…"} />
      </div>
      <p className="-mt-2 text-right text-sm">
        <Link href="/my-bookings" className="text-emerald-300 hover:text-emerald-200">
          Go to My bookings →
        </Link>
      </p>

      <div className="grid gap-6 lg:grid-cols-2">
        <form onSubmit={saveProfile} className="glass space-y-4 p-6" noValidate>
          <h2 className="font-semibold text-white">Personal details</h2>
          <label className="block">
            <span className="mb-1.5 flex items-center gap-1.5 text-xs font-medium text-zinc-400">
              <User className="h-3.5 w-3.5" /> Full name
            </span>
            <input className="input" value={fullName} onChange={(e) => setFullName(e.target.value)} maxLength={120} autoComplete="name" />
          </label>
          <label className="block">
            <span className="mb-1.5 flex items-center gap-1.5 text-xs font-medium text-zinc-400">
              <Mail className="h-3.5 w-3.5" /> Email
            </span>
            <input className="input cursor-not-allowed opacity-60" value={user.email} disabled />
            <span className="mt-1 block text-xs text-zinc-500">Your email is your sign-in and can&apos;t be changed.</span>
          </label>
          <label className="block">
            <span className="mb-1.5 flex items-center gap-1.5 text-xs font-medium text-zinc-400">
              <Phone className="h-3.5 w-3.5" /> Mobile number
            </span>
            <input
              className="input"
              type="tel"
              value={phone}
              onChange={(e) => setPhone(e.target.value)}
              placeholder="+91 98765 43210"
              maxLength={20}
              autoComplete="tel"
            />
          </label>
          {profileError && <p className="text-sm text-rose-300">{profileError}</p>}
          <button type="submit" className="btn-primary" disabled={saving || !dirty}>
            {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : <Save className="h-4 w-4" />} Save changes
          </button>
        </form>

        <form onSubmit={savePassword} className="glass space-y-4 p-6" noValidate>
          <h2 className="font-semibold text-white">Change password</h2>
          <PasswordInput label="Current password" value={currentPassword} onChange={setCurrentPassword} autoComplete="current-password" />
          <PasswordInput label="New password" value={newPassword} onChange={setNewPassword} autoComplete="new-password" />
          <PasswordInput label="Confirm new password" value={confirmPassword} onChange={setConfirmPassword} autoComplete="new-password" />
          {passwordError && <p className="text-sm text-rose-300">{passwordError}</p>}
          <button type="submit" className="btn-primary" disabled={changing || !currentPassword || !newPassword}>
            {changing ? <Loader2 className="h-4 w-4 animate-spin" /> : <KeyRound className="h-4 w-4" />} Update password
          </button>
        </form>
      </div>
    </div>
  );
}

function Stat({ icon, label, value }: { icon: React.ReactNode; label: string; value: string }) {
  return (
    <div className="glass p-4">
      <p className="flex items-center gap-1.5 text-xs text-zinc-400">
        {icon} {label}
      </p>
      <p className="mt-1 text-2xl font-semibold text-white">{value}</p>
    </div>
  );
}

function PasswordInput({
  label,
  value,
  onChange,
  autoComplete,
}: {
  label: string;
  value: string;
  onChange: (v: string) => void;
  autoComplete: string;
}) {
  return (
    <label className="block">
      <span className="mb-1.5 block text-xs font-medium text-zinc-400">{label}</span>
      <input
        className="input"
        type="password"
        value={value}
        onChange={(e) => onChange(e.target.value)}
        maxLength={72}
        autoComplete={autoComplete}
      />
    </label>
  );
}
