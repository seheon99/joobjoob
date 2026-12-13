"use client";
import useSWR from "swr";
import { useStore } from "zustand";
import { useRssSubscriptions } from "@/hooks/use-rss-subscriptions";
import { FEED_KEY, getFeed } from "@/lib/api/get-feed";
import type { Decision } from "@/lib/reader/types";
import { arrangeFeed } from "./arrange-feed";
import { decide } from "./decide";
import { DECISION_STATES } from "./decision-states";
import { dismissToast } from "./dismiss-toast";
import { session } from "./session";
import { undoLast } from "./undo-last";

/** The Feed on screen and the user's decisions about it; the SWR cache holds only the server Feed. */
export function useFeed() {
  const generation = useStore(session, (s) => s.generation);
  // Keyed by session, so a user change fetches the new user's Feed afresh.
  const { data, error, isLoading } = useSWR([FEED_KEY, generation], () =>
    getFeed(window.localStorage),
  );
  const decided = useStore(session, (s) => s.decided);
  const undone = useStore(session, (s) => s.undone);
  const toast = useStore(session, (s) => s.toast);
  const canUndo = useStore(session, (s) => s.history.length > 0);
  const { subscriptions, hasLoaded } = useRssSubscriptions();
  const activeFeeds = new Set(subscriptions.map(({ id }) => id));
  const feed = arrangeFeed(data ?? [], decided, undone).filter(
    ({ source }) =>
      !source.feedId || !hasLoaded || activeFeeds.has(source.feedId),
  );

  /** Decides about the first article in the feed; returns false when it isn't `id`. */
  function choose(action: Decision, id: string) {
    const article = feed[0];
    if (article?.id !== id) return false;
    decide(article, DECISION_STATES[action]);
    return true;
  }

  return {
    feed,
    hasRssSubscriptions: hasLoaded ? subscriptions.length > 0 : undefined,
    choose,
    /** Takes back the last step; undoing a Pick or Discard writes the article back to Received. */
    undo: () => void undoLast(),
    canUndo,
    toast,
    dismissToast,
    error: error as Error | undefined,
    isLoading,
  };
}
