import { apiFetch } from "./api-fetch";
import { problemError } from "./problem-error";
import type { ApiStorage } from "./types";

/** Adds a Google or Apple account to the signed-in account. */
export async function addSocialIdentity(
  provider: "google" | "apple",
  idToken: string,
  storage: ApiStorage,
): Promise<void> {
  const response = await apiFetch(
    `/v1/identities/social/${provider}`,
    storage,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ idToken }),
    },
  );
  if (!response.ok) throw await problemError(response, "연결하지 못했어요.");
}
