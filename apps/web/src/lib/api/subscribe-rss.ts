import { apiFetch } from "./api-fetch";
import type { ApiStorage } from "./types";

export async function subscribeRss(
  url: string,
  storage: ApiStorage,
  importCount?: number,
): Promise<{ url: string; title: string }> {
  // Older API deployments use expectedCount to reject an import they cannot fulfill.
  const response = await apiFetch("/v1/rss-subscriptions", storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ url, importCount, expectedCount: importCount }),
  });
  const body = await response.json().catch(() => null);
  if (!response.ok)
    throw new Error(
      typeof body?.detail === "string"
        ? body.detail
        : "출처를 추가하지 못했어요.",
    );
  return { url: body.url, title: body.title };
}
