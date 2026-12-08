import { apiFetch } from "./api-fetch";
import { getGuestToken, TOKEN_KEY } from "./get-guest-token";

/** Revokes the account session and continues as a new Guest User; the account's data stays on the server. */
export async function logOut(
  storage: Pick<Storage, "getItem" | "setItem" | "removeItem">,
): Promise<void> {
  const response = await apiFetch("/v1/logout", storage, { method: "POST" });
  if (!response.ok) throw new Error("로그아웃하지 못했어요.");
  storage.removeItem(TOKEN_KEY);
  await getGuestToken(storage);
}
