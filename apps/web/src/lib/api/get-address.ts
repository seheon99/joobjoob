import { apiFetch } from "./api-fetch";
import type { AddressState, ApiStorage } from "./types";

export const ADDRESS_KEY = "/v1/address";

export async function getAddress(storage: ApiStorage): Promise<AddressState> {
  const response = await apiFetch(ADDRESS_KEY, storage);
  if (response.status === 403) return { kind: "guest" };
  if (response.status === 404) return { kind: "none" };
  if (!response.ok) throw new Error("주소를 불러오지 못했어요.");
  return { kind: "issued", address: await response.json() };
}
