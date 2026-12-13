import type { ArticleState } from "./types";

/** The `PUT /v1/articles/{id}/state` request, without the `Authorization` header. */
export function articleStateRequest(articleId: string, state: ArticleState) {
  return {
    path: `/v1/articles/${encodeURIComponent(articleId)}/state`,
    init: {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ state }),
    } satisfies RequestInit,
  };
}
