import { createStore } from "zustand/vanilla";
import type { Article, Decision, LibraryEntry } from "@/lib/reader/types";

// shortcut: decisions live in memory until the server accepts them (#65).
type Decided = Record<string, { state: "picked" | "discarded"; at: string }>;
type Snapshot = { decided: Decided; held: string[] };
type ReaderStore = Snapshot & {
  history: Snapshot[];
  decide: (feed: Article[], action: Decision, id: string) => boolean;
  undo: () => void;
};

export function arrangeFeed(articles: Article[], { decided, held }: Snapshot) {
  const received = articles.filter((a) => !decided[a.id]);
  return [
    ...received.filter((a) => !held.includes(a.id)),
    ...held.flatMap((id) => received.filter((a) => a.id === id)),
  ];
}

export function libraryGroups(articles: Article[], { decided }: Snapshot) {
  const list = (state: string): LibraryEntry[] =>
    articles
      .filter((a) => decided[a.id]?.state === state)
      .map((article) => ({ article, at: decided[article.id].at }))
      .sort((x, y) => (y.at ?? "").localeCompare(x.at ?? ""));
  return { picked: list("picked"), discarded: list("discarded") };
}

export function createReaderStore() {
  return createStore<ReaderStore>((set, get) => ({
    decided: {},
    held: [],
    history: [],
    decide: (feed, action, id) => {
      if (feed[0]?.id !== id || (action === "hold" && feed.length < 2))
        return false;
      const { decided, held, history } = get();
      set({
        history: [...history, { decided, held }],
        ...(action === "hold"
          ? { held: [...held.filter((h) => h !== id), id] }
          : {
              decided: {
                ...decided,
                [id]: {
                  state: action === "pick" ? "picked" : "discarded",
                  at: new Date().toISOString(),
                },
              },
            }),
      });
      return true;
    },
    undo: () => {
      const { history } = get();
      const snapshot = history.at(-1);
      if (snapshot) set({ ...snapshot, history: history.slice(0, -1) });
    },
  }));
}
export type ReaderStoreApi = ReturnType<typeof createReaderStore>;
