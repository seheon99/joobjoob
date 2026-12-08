import { apiFetch } from "./api-fetch";

type ApiStorage = Pick<Storage, "getItem" | "setItem">;

export type SubscriptionState =
  | "REQUESTED"
  | "CONFIRMING"
  | "ACTIVE"
  | "NEEDS_ACTION"
  | "STALE"
  | "UNSUBSCRIBED";

/** A catalog newsletter with the caller's subscription state; `signup` is set while signing up by hand is needed. */
export type CatalogNewsletter = {
  id: string;
  name: string;
  description: string;
  signupUrl: string;
  state: SubscriptionState | null;
  lastError: string | null;
  signup: { url: string; address: string; displayName: string | null } | null;
};

export async function getCatalog(
  storage: ApiStorage,
): Promise<CatalogNewsletter[]> {
  const response = await apiFetch("/v1/newsletters", storage);
  if (!response.ok) throw new Error("뉴스레터 목록을 불러오지 못했어요.");
  return (await response.json()).newsletters;
}

/** Subscribes, or retries a subscription that isn't active. */
export async function subscribeNewsletter(
  newsletterId: string,
  storage: ApiStorage,
): Promise<CatalogNewsletter> {
  const response = await apiFetch("/v1/newsletter-subscriptions", storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ newsletterId }),
  });
  const body = await response.json().catch(() => null);
  if (!response.ok)
    throw new Error(
      typeof body?.detail === "string" ? body.detail : "구독하지 못했어요.",
    );
  return body;
}
