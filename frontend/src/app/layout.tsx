import type { Metadata, Viewport } from "next";
import "./globals.css";
import { Navbar } from "@/components/Navbar";
import { ToastProvider } from "@/components/Toast";
import { AuthProvider } from "@/components/AuthProvider";
import { WishlistProvider } from "@/components/WishlistProvider";

export const metadata: Metadata = {
  icons: { icon: "/favicon.svg" },
  title: "StagePass — Live Ticketing, Zero Double-Booking",
  description:
    "High-concurrency ticket booking engine with Redis seat locks, PostgreSQL optimistic locking and idempotent checkout.",
};

export const viewport: Viewport = {
  themeColor: "#09090B",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en">
      <body className="min-h-screen bg-ink-950 font-sans">
        <ToastProvider>
          <AuthProvider>
            <WishlistProvider>
              <div className="bg-aurora pointer-events-none fixed inset-0 -z-10 no-print" aria-hidden />
              <Navbar />
              <main className="mx-auto w-full max-w-7xl px-4 pb-40 pt-6 sm:px-6 lg:px-8">{children}</main>
            </WishlistProvider>
          </AuthProvider>
        </ToastProvider>
      </body>
    </html>
  );
}
