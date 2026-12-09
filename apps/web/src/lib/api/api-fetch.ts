import { authorize } from "./authorize";
import { getGuestToken } from "./get-guest-token";
import type { ApiStorage } from "./types";

export async function apiFetch(
  path: string,
  storage: ApiStorage,
  init: RequestInit = {},
): Promise<Response> {
  return fetch(path, authorize(init, await getGuestToken(storage)));
}
