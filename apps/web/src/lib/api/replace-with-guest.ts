import { getGuestToken, TOKEN_KEY } from "./get-guest-token";
import type { ApiStorage } from "./types";

/** Forgets the stored token and continues as a new Guest User; resolves to the new token. */
export async function replaceWithGuest(storage: ApiStorage): Promise<string> {
  storage.removeItem(TOKEN_KEY);
  return getGuestToken(storage);
}
