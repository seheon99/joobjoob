import { apiFetch } from "./api-fetch";
import type { ApiStorage } from "./types";

export type RssPreview = {
  url: string;
  title: string;
  maxLookbackDays: number;
  articleAges: number[];
  subscribed: boolean;
};

export async function previewRss(
  url: string,
  storage: ApiStorage,
): Promise<RssPreview> {
  const response = await apiFetch("/v1/rss-subscriptions/preview", storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ url }),
  });
  const body = await response.json().catch(() => null);
  if (!response.ok)
    throw new Error(body?.detail ?? "피드를 확인하지 못했어요.");
  return body;
}
