import type { Article } from "@/lib/reader/types";
import { withoutArticle } from "./without-article";

/** The cached feed with `article` put back at the front, once. */
export function withArticleFirst(
  feed: Article[] | undefined,
  article: Article,
) {
  return [article, ...withoutArticle(feed, article)];
}
