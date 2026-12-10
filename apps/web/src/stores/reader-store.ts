import { createStore } from "zustand/vanilla";
import type { Article } from "@/lib/reader/types";

/** One undoable step: a hold remembers the hold order before it, a Pick or Discard its article. */
export type Step =
  | { kind: "hold"; held: string[] }
  | { kind: "decide"; article: Article };
export type Toast = { id: number; message: string };

type ReaderStore = {
  /** Held article ids, oldest first; the order lives only for this session. */
  held: string[];
  history: Step[];
  toast: Toast | null;
  hold: (id: string) => void;
  /** Records a Pick or Discard so it can be undone; the server holds the state. */
  decide: (article: Article) => void;
  /** Takes back the last step and returns it. */
  undo: () => Step | undefined;
  /** Drops the undo step of a decision whose write failed. */
  forget: (id: string) => void;
  /** Puts back the undo step of a decision whose undo write failed. */
  restore: (step: Step & { kind: "decide" }) => void;
  showToast: (message: string) => void;
  dismissToast: (id: number) => void;
  /** Forgets everything held or undoable; called when the signed-in user changes. */
  reset: () => void;
};

export function createReaderStore() {
  return createStore<ReaderStore>((set, get) => ({
    held: [],
    history: [],
    toast: null,
    hold: (id) => {
      const { held, history } = get();
      set({
        held: [...held.filter((h) => h !== id), id],
        history: [...history, { kind: "hold", held }],
      });
    },
    decide: (article) =>
      set({ history: [...get().history, { kind: "decide", article }] }),
    undo: () => {
      const { history } = get();
      const step = history.at(-1);
      if (!step) return undefined;
      if (step.kind === "hold")
        set({ held: step.held, history: history.slice(0, -1) });
      else set({ history: history.slice(0, -1) });
      return step;
    },
    forget: (id) =>
      set({
        history: get().history.filter(
          (s) => s.kind !== "decide" || s.article.id !== id,
        ),
      }),
    restore: (step) => set({ history: [...get().history, step] }),
    showToast: (message) =>
      set({ toast: { id: (get().toast?.id ?? 0) + 1, message } }),
    dismissToast: (id) => {
      if (get().toast?.id === id) set({ toast: null });
    },
    reset: () => set({ held: [], history: [], toast: null }),
  }));
}
export type ReaderStoreApi = ReturnType<typeof createReaderStore>;
