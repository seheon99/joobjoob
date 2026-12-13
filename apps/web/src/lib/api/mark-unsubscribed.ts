import { apiFetch } from "./api-fetch";
import type { ApiStorage, NewsletterSubscription } from "./types";

/** Records that the user opened the newsletter's unsubscribe link. */
export async function markUnsubscribed(
  newsletterId: string,
  storage: ApiStorage,
): Promise<NewsletterSubscription> {
  const response = await apiFetch(
    `/v1/newsletter-subscriptions/${encodeURIComponent(newsletterId)}/unsubscribed`,
    storage,
    { method: "POST" },
  );
  const body = await response.json().catch(() => null);
  if (!response.ok)
    throw new Error(
      typeof body?.detail === "string"
        ? body.detail
        : "구독 해지를 기록하지 못했어요.",
    );
  return body;
}
