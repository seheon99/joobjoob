import type { ScopedMutator } from "swr";
import { FEED_KEY } from "./get-feed";
import { RSS_SUBSCRIPTIONS_KEY } from "./get-rss-subscriptions";

/** Reloads the RSS subscription list and every cached feed after subscribing or unsubscribing; pass `useSWRConfig().mutate`. */
export async function refreshRss(mutate: ScopedMutator) {
  await Promise.all([
    mutate(RSS_SUBSCRIPTIONS_KEY),
    mutate((key) => Array.isArray(key) && key[0] === FEED_KEY),
  ]);
}
