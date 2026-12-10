import { apiUrl } from "./api-url";
import { authorize } from "./authorize";
import { getGuestToken } from "./get-guest-token";
import type { ApiStorage } from "./types";

export async function apiFetch(
  path: string,
  storage: ApiStorage,
  init: RequestInit = {},
): Promise<Response> {
  return fetch(apiUrl(path), authorize(init, await getGuestToken(storage)));
}
