import type { Article, LibraryEntry } from "@/lib/reader/types";
import type { Snapshot } from "./reader-store";

export function libraryGroups(articles: Article[], { decided }: Snapshot) {
  const list = (state: string): LibraryEntry[] =>
    articles
      .filter((a) => decided[a.id]?.state === state)
      .map((article) => ({ article, at: decided[article.id].at }))
      .sort((x, y) => (y.at ?? "").localeCompare(x.at ?? ""));
  return { picked: list("picked"), discarded: list("discarded") };
}
