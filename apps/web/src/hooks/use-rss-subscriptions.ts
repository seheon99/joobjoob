"use client";
import useSWR from "swr";
import {
  getRssSubscriptions,
  RSS_SUBSCRIPTIONS_KEY,
} from "@/lib/api/get-rss-subscriptions";

export function useRssSubscriptions() {
  const { data, error } = useSWR(RSS_SUBSCRIPTIONS_KEY, () =>
    getRssSubscriptions(window.localStorage),
  );
  return {
    subscriptions: data ?? [],
    hasLoaded: data !== undefined,
    error: error as Error | undefined,
  };
}
