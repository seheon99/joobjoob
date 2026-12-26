import { apiFetch } from "./api-fetch";
import { TOKEN_KEY } from "./get-guest-token";
import { problemError } from "./problem-error";
import type { ApiStorage, EmailProof } from "./types";

/** Signs in with a mailed link or code. */
export async function signInWithEmail(
  proof: EmailProof,
  storage: ApiStorage,
): Promise<void> {
  const response = await apiFetch("/v1/sessions/email", storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(proof),
  });
  if (response.status === 409)
    throw new Error(
      "이미 로그인되어 있어요. 로그아웃한 뒤 다시 시도해 주세요.",
    );
  if (!response.ok) throw await problemError(response, "로그인하지 못했어요.");
  const { token }: { token: string } = await response.json();
  // The server revoked the token we sent, so the new one replaces it.
  storage.setItem(TOKEN_KEY, token);
}
