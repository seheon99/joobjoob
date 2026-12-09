import { apiFetch } from "./api-fetch";
import { TOKEN_KEY } from "./get-guest-token";
import type { ApiStorage } from "./types";

/** Links Google or Apple to the current user, or signs in to the account it already belongs to. */
export async function signIn(
  provider: "google" | "apple",
  idToken: string,
  storage: ApiStorage,
): Promise<void> {
  const response = await apiFetch(`/v1/sessions/${provider}`, storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ idToken }),
  });
  if (!response.ok) throw new Error("로그인하지 못했어요.");
  const { token }: { token: string } = await response.json();
  // The server revoked the token we sent, so the new one replaces it.
  storage.setItem(TOKEN_KEY, token);
}
