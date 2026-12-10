import { putArticleState } from "@/lib/api/put-article-state";
import type { ArticleState } from "@/lib/api/types";
import { flushPendingWrites } from "./flush-pending-writes";
import { pendingWrites } from "./pending-writes";
import { session } from "./session";

/** `stale`: the user changed while the write was queued or in flight, so its result no longer matters. */
export type WriteOutcome = "succeeded" | "failed" | "dropped" | "stale";

/**
 * Writes an article's state once that article's previous write has been answered.
 * The write is dropped when the previous one failed, since the server never changed.
 */
export function queueWrite(
  articleId: string,
  state: ArticleState,
): Promise<WriteOutcome> {
  const { generation } = session.getState();
  const current = () => session.getState().generation === generation;
  const previous = pendingWrites.get(articleId)?.succeeded ?? true;
  const outcome = Promise.resolve(previous).then(
    async (go): Promise<WriteOutcome> => {
      if (!current()) return "stale";
      if (!go) return "dropped";
      try {
        await putArticleState(articleId, state, window.localStorage);
        return current() ? "succeeded" : "stale";
      } catch {
        return current() ? "failed" : "stale";
      }
    },
  );
  const pending = { state, succeeded: outcome.then((o) => o !== "failed") };
  pendingWrites.set(articleId, pending);
  // The same function each time, so the listener is only added once.
  window.addEventListener("pagehide", flushPendingWrites);
  return outcome.finally(() => {
    if (pendingWrites.get(articleId) === pending)
      pendingWrites.delete(articleId);
  });
}
