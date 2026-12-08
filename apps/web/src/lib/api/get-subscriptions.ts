import { apiFetch } from "./api-fetch";
import type { ApiStorage, SubscriptionListItem } from "./types";

export async function getSubscriptions(
  storage: ApiStorage,
): Promise<SubscriptionListItem[]> {
  const response = await apiFetch("/v1/subscriptions", storage);
  if (!response.ok) throw new Error("구독 목록을 불러오지 못했어요.");
  return (await response.json()).subscriptions;
}
