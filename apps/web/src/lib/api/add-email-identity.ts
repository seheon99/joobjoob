import { apiFetch } from "./api-fetch";
import { problemError } from "./problem-error";
import type { ApiStorage, EmailProof } from "./types";

/** Adds the address of a linking mail to the account, by its link or code. */
export async function addEmailIdentity(
  proof: EmailProof,
  storage: ApiStorage,
): Promise<void> {
  const response = await apiFetch("/v1/identities/email", storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(proof),
  });
  if (!response.ok)
    throw await problemError(response, "이메일을 연결하지 못했어요.");
}
