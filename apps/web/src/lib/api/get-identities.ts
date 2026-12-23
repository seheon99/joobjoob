import { apiFetch } from "./api-fetch";
import type { ApiStorage, Identity } from "./types";

export const IDENTITIES_KEY = "/v1/identities";

export async function getIdentities(storage: ApiStorage): Promise<Identity[]> {
  const response = await apiFetch(IDENTITIES_KEY, storage);
  if (!response.ok) throw new Error("로그인 방법을 불러오지 못했어요.");
  const { identities }: { identities: Identity[] } = await response.json();
  return identities;
}
