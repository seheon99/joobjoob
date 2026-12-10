import type { Library } from "@/lib/reader/types";
import { apiFetch } from "./api-fetch";
import type { ApiStorage } from "./types";

export const LIBRARY_KEY = "/v1/library";

export async function getLibrary(storage: ApiStorage): Promise<Library> {
  const response = await apiFetch(LIBRARY_KEY, storage);
  if (!response.ok) throw new Error("보관함을 불러오지 못했어요.");
  return response.json();
}
