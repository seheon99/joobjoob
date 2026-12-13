import { apiFetch } from "./api-fetch";
import type { ApiStorage, CatalogNewsletter } from "./types";

export async function getCatalog(
  storage: ApiStorage,
): Promise<CatalogNewsletter[]> {
  const response = await apiFetch("/v1/newsletters", storage);
  if (!response.ok) throw new Error("뉴스레터 목록을 불러오지 못했어요.");
  return (await response.json()).newsletters;
}
