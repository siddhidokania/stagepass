/**
 * The JWT lives in localStorage so every tab of the browser shares one sign-in (the seat-hold session stays
 * per tab, in sessionStorage). Changes are broadcast so the AuthProvider in every tab stays in sync.
 */
const TOKEN_KEY = "stagepass.authToken";
export const AUTH_CHANGED_EVENT = "stagepass:auth-changed";

export function getAuthToken(): string | null {
  if (typeof window === "undefined") return null;
  try {
    return window.localStorage.getItem(TOKEN_KEY);
  } catch {
    return null;
  }
}

export function setAuthToken(token: string): void {
  window.localStorage.setItem(TOKEN_KEY, token);
  window.dispatchEvent(new Event(AUTH_CHANGED_EVENT));
}

export function clearAuthToken(): void {
  if (typeof window === "undefined") return;
  const had = window.localStorage.getItem(TOKEN_KEY) !== null;
  window.localStorage.removeItem(TOKEN_KEY);
  if (had) window.dispatchEvent(new Event(AUTH_CHANGED_EVENT));
}

export const AUTH_TOKEN_STORAGE_KEY = TOKEN_KEY;
