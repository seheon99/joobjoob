import { apiFetch } from "./api-fetch";
import type { ApiStorage, Me } from "./types";

export const ME_KEY = "/v1/me";

export async function getMe(storage: ApiStorage): Promise<Me> {
  const response = await apiFetch(ME_KEY, storage);
  if (!response.ok) throw new Error("내 정보를 불러오지 못했어요.");
  const { linked, provider, name }: Me = await response.json();
  return { linked, provider, name };
}
