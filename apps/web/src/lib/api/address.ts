import { apiFetch } from "./api-fetch";

type ApiStorage = Pick<Storage, "getItem" | "setItem">;

export type PersonalAddress = {
  handle: string;
  address: string;
  displayName: string | null;
};

export type AddressState =
  | { kind: "issued"; address: PersonalAddress }
  | { kind: "none" }
  | { kind: "guest" };

export async function getAddress(storage: ApiStorage): Promise<AddressState> {
  const response = await apiFetch("/v1/address", storage);
  if (response.status === 403) return { kind: "guest" };
  if (response.status === 404) return { kind: "none" };
  if (!response.ok) throw new Error("주소를 불러오지 못했어요.");
  return { kind: "issued", address: await response.json() };
}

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
