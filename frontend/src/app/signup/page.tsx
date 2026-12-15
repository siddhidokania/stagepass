import { Suspense } from "react";
import type { Metadata } from "next";
import { AuthPage } from "@/components/AuthPage";

export const metadata: Metadata = { title: "Create account — StagePass" };

export default function SignupPage() {
  return (
    <Suspense>
      <AuthPage initialMode="signup" />
    </Suspense>
  );
}
