import type { KeyedMutator } from "swr";
import { putArticleState } from "@/lib/api/put-article-state";
import type { ArticleState } from "@/lib/api/types";
import type { Article } from "@/lib/reader/types";
import { readerStore } from "@/stores/use-reader-store";
import { flushPendingWrites } from "./flush-pending-writes";
import { pendingWrites } from "./pending-writes";
import { withArticleFirst } from "./with-article-first";
import { withoutArticle } from "./without-article";

/**
 * Writes an article's state in the background, changing the cached feed first.
 * On failure the article goes back where it was, `revert` undoes the session change, and a toast says so.
 */
export async function writeArticleState(
  mutate: KeyedMutator<Article[]>,
  article: Article,
  state: ArticleState,
  revert: () => void,
) {
  // Received puts the article back in the feed; Picked or Discarded takes it out.
  const [move, moveBack] =
    state === "RECEIVED"
      ? [withArticleFirst, withoutArticle]
      : [withoutArticle, withArticleFirst];
  const pending = { articleId: article.id, state };
  pendingWrites.add(pending);
  // The same function each time, so the listener is only added once.
  window.addEventListener("pagehide", flushPendingWrites);
  try {
    await mutate(
      putArticleState(article.id, state, window.localStorage).then(
        () => undefined,
      ),
      {
        optimisticData: (_committed, displayed) => move(displayed, article),
        rollbackOnError: true,
        populateCache: false,
        revalidate: false,
      },
    );
  } catch {
    // SWR skips its rollback when a later swipe overlapped, so put this article back by hand.
    void mutate((feed) => moveBack(feed, article), { revalidate: false });
    revert();
    readerStore.getState().showToast("저장하지 못해 되돌렸어요.");
  } finally {
    pendingWrites.delete(pending);
  }
}
