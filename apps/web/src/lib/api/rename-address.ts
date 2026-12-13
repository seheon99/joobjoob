import { apiFetch } from "./api-fetch";
import type { ApiStorage, PersonalAddress } from "./types";

/** A blank name clears the display name. */
export async function renameAddress(
  displayName: string,
  storage: ApiStorage,
): Promise<PersonalAddress> {
  const response = await apiFetch("/v1/address", storage, {
    method: "PATCH",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ displayName: displayName.trim() || null }),
  });
  if (!response.ok) throw new Error("이름을 바꾸지 못했어요.");
  return response.json();
}
