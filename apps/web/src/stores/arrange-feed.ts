import type { Article } from "@/lib/reader/types";

/** The feed in the order shown: held articles move to the back, in the order they were held. */
export function arrangeFeed(articles: Article[], held: string[]) {
  return [
    ...articles.filter((a) => !held.includes(a.id)),
    ...held.flatMap((id) => articles.filter((a) => a.id === id)),
  ];
}
