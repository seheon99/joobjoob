import { apiFetch } from "./api-fetch";
import { problemError } from "./problem-error";
import type { ApiStorage, SignInLink } from "./types";

/** Whose link this is and what it will do, without using it. */
export async function previewSignInLink(
  linkToken: string,
  storage: ApiStorage,
): Promise<SignInLink> {
  const response = await apiFetch("/v1/sign-in-emails/preview", storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ linkToken }),
  });
  if (!response.ok)
    throw await problemError(response, "링크를 확인하지 못했어요.");
  return response.json();
}
