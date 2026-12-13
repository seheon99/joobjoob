import { apiFetch } from "./api-fetch";
import type { ApiStorage } from "./types";

/** Free random back parts for the written front part, and a display name to suggest. */
export async function getAddressOptions(
  front: string,
  storage: ApiStorage,
): Promise<{ backs: string[]; displayName: string }> {
  const response = await apiFetch(
    `/v1/address/options?front=${encodeURIComponent(front)}`,
    storage,
  );
  if (!response.ok) throw new Error("주소 후보를 만들지 못했어요.");
  return response.json();
}
