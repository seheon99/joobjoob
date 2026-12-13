import { apiFetch } from "./api-fetch";
import type { ApiStorage, NewsletterRequest } from "./types";

export async function createNewsletterRequest(
  nameOrUrl: string,
  storage: ApiStorage,
): Promise<NewsletterRequest> {
  const response = await apiFetch("/v1/newsletter-requests", storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ nameOrUrl }),
  });
  const body = await response.json().catch(() => null);
  if (!response.ok)
    throw new Error(
      typeof body?.detail === "string"
        ? body.detail
        : "뉴스레터를 요청하지 못했어요.",
    );
  return body;
}
