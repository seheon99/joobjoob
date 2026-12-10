import { apiUrl } from "./api-url";
import { authorize } from "./authorize";
import { getGuestToken } from "./get-guest-token";
import { hasSessionEnded } from "./has-session-ended";
import { replaceWithGuest } from "./replace-with-guest";
import { sessionEndedListeners } from "./session-ended-listeners";
import { storedToken } from "./stored-token";
import type { ApiStorage } from "./types";

const SAFE_METHODS = new Set(["GET", "HEAD"]);

/**
 * Calls the API with the stored token. If the session has ended, continues as a new guest and retries a read; a
 * write is never resent as someone else, so its 401 is returned.
 */
export async function apiFetch(
  path: string,
  storage: ApiStorage,
  init: RequestInit = {},
): Promise<Response> {
  const token = await getGuestToken(storage);
  const response = await fetch(apiUrl(path), authorize(init, token));
  if (response.status !== 401 || !(await hasSessionEnded(path, token))) {
    return response;
  }
  // Only the first request to notice replaces the token; the others reuse the new one.
  if (storedToken(storage) === token) {
    await replaceWithGuest(storage);
    for (const listener of sessionEndedListeners) listener();
  }
  if (!SAFE_METHODS.has((init.method ?? "GET").toUpperCase())) return response;
  return fetch(apiUrl(path), authorize(init, await getGuestToken(storage)));
}
