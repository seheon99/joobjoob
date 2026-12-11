import type { Article } from "@/lib/reader/types";

/**
 * The Feed as shown: the server Feed without the articles decided this session,
 * plus any article restored by Undo. An undone article the server Feed
 * no longer has (a refetch dropped it after its decision) goes first, where it was when decided.
 */
export function arrangeFeed(
  articles: Article[],
  decided: Record<string, unknown>,
  undone: Record<string, Article>,
) {
  const missing = Object.values(undone).filter(
    (u) => !articles.some((a) => a.id === u.id),
  );
  return [...missing, ...articles].filter((a) => !Object.hasOwn(decided, a.id));
}
