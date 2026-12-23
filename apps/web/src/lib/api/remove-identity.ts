import { apiFetch } from "./api-fetch";
import { problemError } from "./problem-error";
import type { ApiStorage } from "./types";

export async function removeIdentity(
  id: string,
  storage: ApiStorage,
): Promise<void> {
  const response = await apiFetch(`/v1/identities/${id}`, storage, {
    method: "DELETE",
  });
  if (!response.ok) throw await problemError(response, "해제하지 못했어요.");
}
