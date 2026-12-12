import type { LibraryArticle } from "@/lib/reader/types";

const dayKey = (at: Date) =>
  `${at.getFullYear()}-${at.getMonth()}-${at.getDate()}`;

/**
 * Splits articles (newest decision first) into one group per local calendar day, labelled
 * 오늘, 어제, or the date and weekday — with the year only when it isn't this year.
 */
export function groupByDay(articles: LibraryArticle[], now = new Date()) {
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  const groups: { key: string; label: string; articles: LibraryArticle[] }[] =
    [];
  for (const article of articles) {
    const at = new Date(article.decidedAt);
    const key = dayKey(at);
    let group = groups.find((g) => g.key === key);
    if (!group) {
      const label =
        key === dayKey(now)
          ? "오늘"
          : key === dayKey(yesterday)
            ? "어제"
            : at.toLocaleDateString("ko-KR", {
                year:
                  at.getFullYear() === now.getFullYear()
                    ? undefined
                    : "numeric",
                month: "long",
                day: "numeric",
                weekday: "long",
              });
      group = { key, label, articles: [] };
      groups.push(group);
    }
    group.articles.push(article);
  }
  return groups;
}
