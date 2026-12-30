import { apiFetch } from "./api-fetch";
import type { ApiStorage, PersonalAddress } from "./types";

export async function issueAddress(
  handle: string,
  displayName: string,
  storage: ApiStorage,
): Promise<PersonalAddress> {
  const response = await apiFetch("/v1/address", storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ handle, displayName }),
  });
  if (!response.ok) throw new Error("주소를 만들지 못했어요.");
  return response.json();
}
