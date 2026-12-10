import { apiUrl } from "@/lib/api/api-url";
import { articleStateRequest } from "@/lib/api/article-state-request";
import { authorize } from "@/lib/api/authorize";
import { storedToken } from "@/lib/api/stored-token";
import { pendingWrites } from "./pending-writes";

/**
 * Sends each article's latest unanswered state with `keepalive`, so it outlives the page; used on `pagehide`.
 * Best effort: it isn't ordered against requests already in flight, and whatever doesn't land is lost.
 */
export function flushPendingWrites() {
  // Read synchronously: the page may be gone before an awaited token arrives.
  const token = storedToken(window.localStorage);
  if (!token) return;
  for (const [articleId, { state }] of pendingWrites) {
    const { path, init } = articleStateRequest(articleId, state);
    void fetch(apiUrl(path), {
      ...authorize(init, token),
      keepalive: true,
    }).catch(() => {});
  }
}
