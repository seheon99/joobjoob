import { apiFetch } from "./api-fetch";
import type { ApiStorage, Me } from "./types";

export const ME_KEY = "/v1/me";

export async function getMe(storage: ApiStorage): Promise<Me> {
  const response = await apiFetch(ME_KEY, storage);
  if (!response.ok) throw new Error("내 정보를 불러오지 못했어요.");
  const raw = await response.text();
  // JSON.parse rounds integers above Number.MAX_SAFE_INTEGER. Keep the API's integer as
  // a decimal string so local state and future requests preserve every bit.
  const exact = raw.replace(/("id"\s*:\s*)(\d+)/, '$1"$2"');
  return JSON.parse(exact) as Me;
}
