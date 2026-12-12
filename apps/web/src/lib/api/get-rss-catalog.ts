import { apiFetch } from "./api-fetch";
import type { ApiStorage } from "./types";

export const RSS_CATALOG_KEY = "/v1/rss-catalog";

type CatalogFeed = {
  url: string;
  title: string;
  description: string | null;
};

export async function getRssCatalog(
  storage: ApiStorage,
): Promise<CatalogFeed[]> {
  const response = await apiFetch(RSS_CATALOG_KEY, storage);
  if (!response.ok) throw new Error("추천 RSS를 불러오지 못했어요.");
  return (await response.json()).feeds;
}
