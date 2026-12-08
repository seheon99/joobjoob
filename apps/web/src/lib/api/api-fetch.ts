import { getGuestToken } from "./get-guest-token";

export async function apiFetch(
  path: string,
  storage: Pick<Storage, "getItem" | "setItem">,
  init: RequestInit = {},
): Promise<Response> {
  const headers = new Headers(init.headers);
  headers.set("Authorization", `Bearer ${await getGuestToken(storage)}`);
  return fetch(path, { ...init, headers });
}
