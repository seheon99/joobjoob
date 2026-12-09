import type { Article } from "@/lib/reader/types";
import type { Snapshot } from "./reader-store";

export function arrangeFeed(articles: Article[], { decided, held }: Snapshot) {
  const received = articles.filter((a) => !decided[a.id]);
  return [
    ...received.filter((a) => !held.includes(a.id)),
    ...held.flatMap((id) => received.filter((a) => a.id === id)),
  ];
}
