import { apiFetch } from "./api-fetch";
import { problemError } from "./problem-error";
import type { ApiStorage } from "./types";

/** Mails a sign-in link and code; for an Account User they add the address to the account instead. */
export async function requestSignInEmail(
  email: string,
  storage: ApiStorage,
): Promise<void> {
  const response = await apiFetch("/v1/sign-in-emails", storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ email }),
  });
  if (!response.ok)
    throw await problemError(response, "메일을 보내지 못했어요.");
}
