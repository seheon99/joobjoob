import type { Article } from "@/lib/reader/types";
import { apiFetch } from "./api-fetch";
import type { ApiStorage } from "./types";

export const FEED_KEY = "/v1/feed";

export async function getFeed(storage: ApiStorage): Promise<Article[]> {
  const response = await apiFetch(FEED_KEY, storage);
  if (!response.ok) throw new Error("소식을 불러오지 못했어요.");
  return (await response.json()).articles;
}
