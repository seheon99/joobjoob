import { apiFetch } from "./api-fetch";
import type { ApiStorage } from "./types";

/** A single-use nonce for the current user, passed to Google or Apple and checked by the server on sign-in. */
export async function getSignInNonce(storage: ApiStorage): Promise<string> {
  const response = await apiFetch("/v1/sign-in-nonces", storage, {
    method: "POST",
  });
  if (!response.ok) throw new Error("로그인을 준비하지 못했어요.");
  const { nonce }: { nonce: string } = await response.json();
  return nonce;
}
