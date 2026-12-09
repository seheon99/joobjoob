"use client";
import useSWR from "swr";
import { FEED_KEY, getFeed } from "@/lib/api/get-feed";
import { putArticleState } from "@/lib/api/put-article-state";
import type { ArticleState } from "@/lib/api/types";
import { flushPendingWrites } from "@/lib/feed/flush-pending-writes";
import { pendingWrites } from "@/lib/feed/pending-writes";
import type { Article, Decision } from "@/lib/reader/types";
import { arrangeFeed } from "@/stores/arrange-feed";
import { readerStore, useReaderStore } from "@/stores/use-reader-store";

export function useFeed() {
  const { data, error, isLoading, mutate } = useSWR(FEED_KEY, () =>
    getFeed(window.localStorage),
  );
  const held = useReaderStore((s) => s.held);
  const toast = useReaderStore((s) => s.toast);
  const canUndo = useReaderStore((s) => s.history.length > 0);
  const articles = data ?? [];
  const feed = arrangeFeed(articles, held);

  /** Decides about the first article in the feed; returns false when it isn't `id` or can't be held. */
  function choose(action: Decision, id: string) {
    const article = feed[0];
    if (article?.id !== id || (action === "hold" && feed.length < 2))
      return false;
    if (action === "hold") {
      readerStore.getState().hold(id);
      return true;
    }
    const state = action === "pick" ? "picked" : "discarded";
    readerStore.getState().decide(article, state);
    void write(article, state === "picked" ? "PICKED" : "DISCARDED");
    return true;
  }

  /** Takes back the last step; undoing a Pick or Discard writes the article back to Received. */
  function undo() {
    const step = readerStore.getState().undo();
    if (step?.kind === "decide")
      void write(step.article, "RECEIVED", () =>
        readerStore.getState().restore(step),
      );
  }

  /** Writes an article's state in the background, changing the cached feed first. */
  async function write(
    article: Article,
    state: ArticleState,
    revert = () => readerStore.getState().forget(article.id),
  ) {
    const place = (list: Article[] | undefined, inFeed: boolean) => {
      const rest = (list ?? []).filter((a) => a.id !== article.id);
      return inFeed ? [article, ...rest] : rest;
    };
    const received = state === "RECEIVED";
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
          optimisticData: (_committed, displayed) => place(displayed, received),
          rollbackOnError: true,
          populateCache: false,
          revalidate: false,
        },
      );
    } catch {
      // SWR skips its rollback when a later swipe overlapped, so put this article back by hand.
      void mutate((list) => place(list, !received), { revalidate: false });
      revert();
      readerStore.getState().showToast("저장하지 못해 되돌렸어요.");
    } finally {
      pendingWrites.delete(pending);
    }
  }

  return {
    articles,
    feed,
    choose,
    undo,
    canUndo,
    toast,
    error: error as Error | undefined,
    isLoading,
  };
}
