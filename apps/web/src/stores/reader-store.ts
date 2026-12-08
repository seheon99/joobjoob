import { createStore } from "zustand/vanilla";
import type { Article, Decision } from "@/lib/reader/types";

// shortcut: decisions live in memory until the server accepts them (#65).
type Decided = Record<string, { state: "picked" | "discarded"; at: string }>;
export type Snapshot = { decided: Decided; held: string[] };
type ReaderStore = Snapshot & {
  history: Snapshot[];
  decide: (feed: Article[], action: Decision, id: string) => boolean;
  undo: () => void;
  /** Forgets everything decided, held or undoable; called when the signed-in user changes. */
  reset: () => void;
};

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
    reset: () => set({ decided: {}, held: [], history: [] }),
  }));
}
export type ReaderStoreApi = ReturnType<typeof createReaderStore>;
