import { apiFetch } from "./api-fetch";
import { replaceWithGuest } from "./replace-with-guest";
import type { ApiStorage } from "./types";

/** Revokes the account session and continues as a new Guest User; the account's data stays on the server. */
export async function logOut(storage: ApiStorage): Promise<void> {
  const response = await apiFetch("/v1/logout", storage, { method: "POST" });
  if (!response.ok) throw new Error("로그아웃하지 못했어요.");
  await replaceWithGuest(storage);
}
