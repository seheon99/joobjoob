import { articleStateRequest } from "@/lib/api/article-state-request";
import { TOKEN_KEY } from "@/lib/api/get-guest-token";
import { pendingWrites } from "./pending-writes";

/**
 * Sends unanswered state writes again with `keepalive`, so they outlive the page; used on `pagehide`.
 * Writes are absolute and idempotent, so a copy landing next to the original changes nothing.
 * Best effort: whatever doesn't land is lost.
 */
export function flushPendingWrites() {
  const token = window.localStorage.getItem(TOKEN_KEY);
  if (!token) return;
  for (const { articleId, state } of pendingWrites) {
    const { path, init } = articleStateRequest(articleId, state);
    const headers = new Headers(init.headers);
    headers.set("Authorization", `Bearer ${token}`);
    void fetch(path, { ...init, headers, keepalive: true }).catch(() => {});
  }
}
