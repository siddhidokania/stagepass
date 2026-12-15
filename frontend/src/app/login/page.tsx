import { Suspense } from "react";
import type { Metadata } from "next";
import { AuthPage } from "@/components/AuthPage";

export const metadata: Metadata = { title: "Sign in — StagePass" };

export default function LoginPage() {
  return (
    <Suspense>
      <AuthPage initialMode="login" />
    </Suspense>
  );
}
