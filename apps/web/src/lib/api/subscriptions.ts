import { apiFetch } from "./api-fetch";
import type { CatalogNewsletter, SubscriptionState } from "./newsletters";

type ApiStorage = Pick<Storage, "getItem" | "setItem">;

export type SubscriptionAction = "RETRY" | "UNSUBSCRIBE";

/** A newsletter subscription with its newest letter's date and unsubscribe link, and what the user can do now. */
export type NewsletterSubscription = {
  kind: "NEWSLETTER";
  newsletterId: string;
  name: string;
  state: SubscriptionState;
  lastError: string | null;
  latestLetterAt: string | null;
  unsubscribeUrl: string | null;
  actions: SubscriptionAction[];
  signup: CatalogNewsletter["signup"];
};

/** One item of the subscription list; newsletter requests join it as their own kind. */
export type SubscriptionListItem = NewsletterSubscription;

export async function getSubscriptions(
  storage: ApiStorage,
): Promise<SubscriptionListItem[]> {
  const response = await apiFetch("/v1/subscriptions", storage);
  if (!response.ok) throw new Error("구독 목록을 불러오지 못했어요.");
  return (await response.json()).subscriptions;
}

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
