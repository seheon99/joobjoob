import type { Article } from "@/lib/reader/types";

/**
 * The Feed as shown: the server Feed without the articles decided this session,
 * with held articles at the back in the order they were held.
 */
export function arrangeFeed(
  articles: Article[],
  decided: Record<string, unknown>,
  held: string[],
) {
  const received = articles.filter((a) => !Object.hasOwn(decided, a.id));
  return [
    ...received.filter((a) => !held.includes(a.id)),
    ...held.flatMap((id) => received.filter((a) => a.id === id)),
  ];
}
