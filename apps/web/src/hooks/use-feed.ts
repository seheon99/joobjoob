"use client";
import useSWR from "swr";
import { FEED_KEY, getFeed } from "@/lib/api/get-feed";
import { writeArticleState } from "@/lib/feed/write-article-state";
import { DECISION_STATES } from "@/lib/reader/decision-states";
import type { Decision } from "@/lib/reader/types";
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
    const { decided, stored } = DECISION_STATES[action];
    readerStore.getState().decide(article, decided);
    void writeArticleState(mutate, article, stored, () =>
      readerStore.getState().forget(article.id),
    );
    return true;
  }

  /** Takes back the last step; undoing a Pick or Discard writes the article back to Received. */
  function undo() {
    const step = readerStore.getState().undo();
    if (step?.kind === "decide")
      void writeArticleState(mutate, step.article, "RECEIVED", () =>
        readerStore.getState().restore(step),
      );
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
