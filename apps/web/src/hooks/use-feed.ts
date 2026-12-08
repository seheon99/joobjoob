"use client";
import useSWR from "swr";
import { apiFetch } from "@/lib/api/api-fetch";
import type { Article } from "@/lib/reader/types";
import { arrangeFeed } from "@/stores/reader-store";
import { useReaderStore } from "@/stores/use-reader-store";

export const FEED_KEY = "/v1/feed";

export async function getFeed(
  storage: Pick<Storage, "getItem" | "setItem">,
): Promise<Article[]> {
  const response = await apiFetch(FEED_KEY, storage);
  if (!response.ok) throw new Error("소식을 불러오지 못했어요.");
  return (await response.json()).articles;
}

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
    // shortcut: sources come from the feed's articles until a source list endpoint exists (#72).
    sources: [...new Set(articles.map((a) => a.source.title))],
    error: error as Error | undefined,
    isLoading,
  };
}
