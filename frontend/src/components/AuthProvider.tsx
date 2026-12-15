"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from "react";
import { usePathname, useRouter } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import {
  AUTH_CHANGED_EVENT,
  AUTH_TOKEN_STORAGE_KEY,
  clearAuthToken,
  getAuthToken,
  setAuthToken,
} from "@/lib/authToken";
import type { AuthResponse, SignupRequest, UserProfile } from "@/lib/types";

type AuthStatus = "loading" | "authenticated" | "anonymous";

interface AuthContextValue {
  status: AuthStatus;
  user: UserProfile | null;
  login: (email: string, password: string) => Promise<UserProfile>;
  signup: (payload: SignupRequest) => Promise<UserProfile>;
  logout: () => void;
  /** True right after the user pressed Sign out, so protected pages go home instead of to the sign-in page. */
  signedOutByUser: boolean;
  setUser: (user: UserProfile) => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth must be used inside <AuthProvider>");
  return ctx;
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [status, setStatus] = useState<AuthStatus>("loading");
  const [user, setUserState] = useState<UserProfile | null>(null);
  const [signedOutByUser, setSignedOutByUser] = useState(false);
  const loadSeq = useRef(0);

  /** Reads the saved token and loads the profile it belongs to. */
  const load = useCallback(async () => {
    const seq = ++loadSeq.current;
    if (!getAuthToken()) {
      setUserState(null);
      setStatus("anonymous");
      return;
    }
    try {
      const me = await api.me();
      if (seq !== loadSeq.current) return;
      setUserState(me);
      setStatus("authenticated");
    } catch (err) {
      if (seq !== loadSeq.current) return;
      if (err instanceof ApiError && err.status === 401) {
        clearAuthToken();
        setUserState(null);
        setStatus("anonymous");
      } else {
        // Backend unreachable: keep the token, show the user as signed out until it comes back.
        setUserState(null);
        setStatus("anonymous");
      }
    }
  }, []);

  useEffect(() => {
    void load();
    const onChange = () => void load();
    const onStorage = (e: StorageEvent) => {
      if (e.key === AUTH_TOKEN_STORAGE_KEY || e.key === null) void load();
    };
    window.addEventListener(AUTH_CHANGED_EVENT, onChange);
    window.addEventListener("storage", onStorage);
    return () => {
      window.removeEventListener(AUTH_CHANGED_EVENT, onChange);
      window.removeEventListener("storage", onStorage);
    };
  }, [load]);

  const accept = useCallback((res: AuthResponse) => {
    loadSeq.current++;
    setSignedOutByUser(false);
    setUserState(res.user);
    setStatus("authenticated");
    setAuthToken(res.token);
    return res.user;
  }, []);

  const login = useCallback(async (email: string, password: string) => accept(await api.login(email, password)), [accept]);
  const signup = useCallback(async (payload: SignupRequest) => accept(await api.signup(payload)), [accept]);

  const logout = useCallback(() => {
    loadSeq.current++;
    setSignedOutByUser(true);
    clearAuthToken();
    setUserState(null);
    setStatus("anonymous");
  }, []);

  const value = useMemo(
    () => ({ status, user, login, signup, logout, signedOutByUser, setUser: setUserState }),
    [status, user, login, signup, logout, signedOutByUser],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

/**
 * For pages that only make sense signed in: sends anonymous visitors to /login and brings them back afterwards.
 * Returns the user once known, or null while loading / redirecting.
 */
export function useRequireAuth(): UserProfile | null {
  const { status, user, signedOutByUser } = useAuth();
  const router = useRouter();
  const pathname = usePathname();

  useEffect(() => {
    if (status === "anonymous") {
      router.replace(signedOutByUser ? "/" : `/login?next=${encodeURIComponent(pathname || "/")}`);
    }
  }, [status, signedOutByUser, router, pathname]);

  return status === "authenticated" ? user : null;
}
