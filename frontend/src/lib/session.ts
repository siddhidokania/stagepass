import { uuidv4 } from "./uuid";

const KEY = "stagepass.sessionId";

/**
 * One session per browser tab: sessionStorage is tab-scoped, so two tabs of the same browser
 * behave like two different buyers — perfect for the multi-tab concurrency demo. The id survives
 * page reloads within the tab so your holds are recognised after a refresh.
 */
export function getSessionId(): string {
  if (typeof window === "undefined") return "";
  let id = window.sessionStorage.getItem(KEY);
  if (!id) {
    id = uuidv4();
    window.sessionStorage.setItem(KEY, id);
  }
  return id;
}

export function shortSession(id: string): string {
  return id ? id.slice(0, 8).toUpperCase() : "--------";
}
