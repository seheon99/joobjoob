import { apiFetch } from "./api-fetch";
import { articleStateRequest } from "./article-state-request";
import type { ApiStorage, ArticleState } from "./types";

/** Sets an article's state on the server; throws when the write isn't accepted. */
export async function putArticleState(
  articleId: string,
  state: ArticleState,
  storage: ApiStorage,
): Promise<void> {
  const { path, init } = articleStateRequest(articleId, state);
  const response = await apiFetch(path, storage, init);
  if (!response.ok) throw new Error("소식 상태를 저장하지 못했어요.");
}
