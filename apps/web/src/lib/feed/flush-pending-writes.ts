import { articleStateRequest } from "@/lib/api/article-state-request";
import { authorize } from "@/lib/api/authorize";
import { storedToken } from "@/lib/api/stored-token";
import { pendingWrites } from "./pending-writes";

/**
 * Sends unanswered state writes again with `keepalive`, so they outlive the page; used on `pagehide`.
 * Writes are absolute and idempotent, so a copy landing next to the original changes nothing.
 * Best effort: whatever doesn't land is lost.
 */
export function flushPendingWrites() {
  // Read synchronously: the page may be gone before an awaited token arrives.
  const token = storedToken(window.localStorage);
  if (!token) return;
  for (const { articleId, state } of pendingWrites) {
    const { path, init } = articleStateRequest(articleId, state);
    void fetch(path, { ...authorize(init, token), keepalive: true }).catch(
      () => {},
    );
  }
}
