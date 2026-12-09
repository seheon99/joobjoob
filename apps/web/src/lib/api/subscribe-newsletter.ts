import { apiFetch } from "./api-fetch";
import type { ApiStorage, CatalogNewsletter } from "./types";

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
