import { apiFetch } from "./api-fetch";
import { replaceWithGuest } from "./replace-with-guest";
import type { ApiStorage } from "./types";

/**
 * Withdraws an Account User, or deletes a Guest User's data, on the server, then continues as a new Guest User.
 * Clearing the token alone would leave the data on the server, so the server's answer comes first.
 */
export async function withdraw(storage: ApiStorage): Promise<void> {
  const response = await apiFetch("/v1/me", storage, { method: "DELETE" });
  if (!response.ok) throw new Error("삭제하지 못했어요.");
  await replaceWithGuest(storage);
}
