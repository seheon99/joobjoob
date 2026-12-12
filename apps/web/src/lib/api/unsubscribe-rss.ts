import { apiFetch } from "./api-fetch";
import { RSS_SUBSCRIPTIONS_KEY } from "./get-rss-subscriptions";
import type { ApiStorage } from "./types";

export async function unsubscribeRss(
  id: string,
  storage: ApiStorage,
): Promise<void> {
  const response = await apiFetch(
    `${RSS_SUBSCRIPTIONS_KEY}/${encodeURIComponent(id)}`,
    storage,
    {
      method: "DELETE",
    },
  );
  if (!response.ok) throw new Error("RSS 구독을 해지하지 못했어요.");
}
