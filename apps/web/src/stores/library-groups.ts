import type { LibraryEntry } from "@/lib/reader/types";
import type { Decided } from "./reader-store";

export function libraryGroups(decided: Record<string, Decided>) {
  const list = (state: Decided["state"]): LibraryEntry[] =>
    Object.values(decided)
      .filter((d) => d.state === state)
      .map(({ article, at }) => ({ article, at }))
      .sort((x, y) => (y.at ?? "").localeCompare(x.at ?? ""));
  return { picked: list("picked"), discarded: list("discarded") };
}
