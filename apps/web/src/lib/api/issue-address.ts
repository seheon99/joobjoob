import { apiFetch } from "./api-fetch";
import type { ApiStorage, PersonalAddress } from "./types";

export async function issueAddress(
  front: string,
  back: string,
  displayName: string,
  storage: ApiStorage,
): Promise<PersonalAddress> {
  const response = await apiFetch("/v1/address", storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ front, back, displayName }),
  });
  if (response.status === 409) {
    throw new Error("이미 쓰이는 주소예요. 다른 뒷부분을 골라 주세요.");
  }
  if (!response.ok) throw new Error("주소를 만들지 못했어요.");
  return response.json();
}
