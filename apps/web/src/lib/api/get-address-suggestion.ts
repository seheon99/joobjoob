import { apiFetch } from "./api-fetch";
import type { ApiStorage } from "./types";

/** Suggests the Account User's provider name, or the chosen handle when there is no profile name. */
export async function getAddressSuggestion(
  handle: string,
  storage: ApiStorage,
): Promise<{ displayName: string; address: string }> {
  const response = await apiFetch(
    `/v1/address/suggestion?handle=${encodeURIComponent(handle)}`,
    storage,
  );
  if (!response.ok) throw new Error("주소 이름을 불러오지 못했어요.");
  return response.json();
}
