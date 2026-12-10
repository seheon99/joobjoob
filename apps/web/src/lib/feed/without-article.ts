import type { Article } from "@/lib/reader/types";

/** The cached feed with `article` taken out. */
export function withoutArticle(feed: Article[] | undefined, article: Article) {
  return (feed ?? []).filter((a) => a.id !== article.id);
}
