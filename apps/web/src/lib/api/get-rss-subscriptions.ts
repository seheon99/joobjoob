import { apiFetch } from "./api-fetch";
import type { ApiStorage, RssSubscription } from "./types";

export const RSS_SUBSCRIPTIONS_KEY = "/v1/rss-subscriptions";

export async function getRssSubscriptions(
  storage: ApiStorage,
): Promise<RssSubscription[]> {
  const response = await apiFetch(RSS_SUBSCRIPTIONS_KEY, storage);
  if (!response.ok) throw new Error("RSS 구독을 불러오지 못했어요.");
  return (await response.json()).subscriptions;
}
