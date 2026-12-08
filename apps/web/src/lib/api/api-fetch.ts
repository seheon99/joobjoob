import { getGuestToken } from "./get-guest-token";
import type { ApiStorage } from "./types";

export async function apiFetch(
  path: string,
  storage: ApiStorage,
  init: RequestInit = {},
): Promise<Response> {
  const headers = new Headers(init.headers);
  headers.set("Authorization", `Bearer ${await getGuestToken(storage)}`);
  return fetch(path, { ...init, headers });
}
