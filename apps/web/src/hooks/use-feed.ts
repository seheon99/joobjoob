"use client";
import useSWR from "swr";
import { FEED_KEY, getFeed } from "@/lib/api/get-feed";
import { arrangeFeed } from "@/stores/arrange-feed";
import { useReaderStore } from "@/stores/use-reader-store";

export function useFeed() {
  const { data, error, isLoading } = useSWR(FEED_KEY, () =>
    getFeed(window.localStorage),
  );
  const decided = useReaderStore((s) => s.decided);
  const held = useReaderStore((s) => s.held);
  const articles = data ?? [];
  return {
    articles,
    feed: arrangeFeed(articles, { decided, held }),
    error: error as Error | undefined,
    isLoading,
  };
}
