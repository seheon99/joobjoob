import { createStore } from "zustand/vanilla";
import type { DecidedState } from "@/lib/reader/decision-states";
import type { Article } from "@/lib/reader/types";

/** A Pick or Discard made in this session; the server holds the state, this keeps it for Undo and the library. */
export type Decided = {
  article: Article;
  state: DecidedState;
  at: string;
};
/** One undoable step: a hold remembers the hold order before it. */
export type Step =
  | { kind: "hold"; held: string[] }
  | ({ kind: "decide" } & Decided);
export type Toast = { id: number; message: string };

type ReaderStore = {
  /** Held article ids, oldest first; the order lives only for this session. */
  held: string[];
  decided: Record<string, Decided>;
  history: Step[];
  toast: Toast | null;
  hold: (id: string) => void;
  decide: (article: Article, state: Decided["state"]) => void;
  /** Takes back the last step and returns it. */
  undo: () => Step | undefined;
  /** Drops a decision whose write failed, along with its undo step. */
  forget: (id: string) => void;
  /** Puts back a decision whose undo write failed. */
  restore: (step: Step & { kind: "decide" }) => void;
  showToast: (message: string) => void;
  dismissToast: (id: number) => void;
  /** Forgets everything held, decided or undoable; called when the signed-in user changes. */
  reset: () => void;
};

export function createReaderStore() {
  return createStore<ReaderStore>((set, get) => ({
    held: [],
    decided: {},
    history: [],
    toast: null,
    hold: (id) => {
      const { held, history } = get();
      set({
        held: [...held.filter((h) => h !== id), id],
        history: [...history, { kind: "hold", held }],
      });
    },
    decide: (article, state) => {
      const { decided, history } = get();
      const entry = { article, state, at: new Date().toISOString() };
      set({
        decided: { ...decided, [article.id]: entry },
        history: [...history, { kind: "decide", ...entry }],
      });
    },
    undo: () => {
      const { history, decided } = get();
      const step = history.at(-1);
      if (!step) return undefined;
      if (step.kind === "hold")
        set({ held: step.held, history: history.slice(0, -1) });
      else {
        const { [step.article.id]: _, ...rest } = decided;
        set({ decided: rest, history: history.slice(0, -1) });
      }
      return step;
    },
    forget: (id) => {
      const { [id]: _, ...rest } = get().decided;
      set({
        decided: rest,
        history: get().history.filter(
          (s) => s.kind !== "decide" || s.article.id !== id,
        ),
      });
    },
    restore: ({ kind: _, ...entry }) => {
      const { decided, history } = get();
      set({
        decided: { ...decided, [entry.article.id]: entry },
        history: [...history, { kind: "decide", ...entry }],
      });
    },
    showToast: (message) =>
      set({ toast: { id: (get().toast?.id ?? 0) + 1, message } }),
    dismissToast: (id) => {
      if (get().toast?.id === id) set({ toast: null });
    },
    reset: () => set({ held: [], decided: {}, history: [], toast: null }),
  }));
}
export type ReaderStoreApi = ReturnType<typeof createReaderStore>;
