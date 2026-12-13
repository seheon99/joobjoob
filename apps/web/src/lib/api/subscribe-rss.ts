import { apiFetch } from "./api-fetch";
import type { ApiStorage } from "./types";

export class RssImportConflict extends Error {}

export async function subscribeRss(
  url: string,
  storage: ApiStorage,
  importCount: number,
): Promise<{ url: string; title: string }> {
  const response = await apiFetch("/v1/rss-subscriptions", storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ url, importCount }),
  });
  const body = await response.json().catch(() => null);
  if (!response.ok) {
    const message =
      typeof body?.detail === "string"
        ? body.detail
        : "출처를 추가하지 못했어요.";
    throw response.status === 409
      ? new RssImportConflict(message)
      : new Error(message);
  }
  return { url: body.url, title: body.title };
}
