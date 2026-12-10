import type { Article } from "@/lib/reader/types";

/**
 * The Feed as shown: the server Feed without the articles decided this session,
 * with held articles at the back in the order they were held. An undone article the server Feed
 * no longer has (a refetch dropped it after its decision) goes first, where it was when decided.
 */
export function arrangeFeed(
  articles: Article[],
  decided: Record<string, unknown>,
  undone: Record<string, Article>,
  held: string[],
) {
  const missing = Object.values(undone).filter(
    (u) => !articles.some((a) => a.id === u.id),
  );
  const received = [...missing, ...articles].filter(
    (a) => !Object.hasOwn(decided, a.id),
  );
  return [
    ...received.filter((a) => !held.includes(a.id)),
    ...held.flatMap((id) => received.filter((a) => a.id === id)),
  ];
}
