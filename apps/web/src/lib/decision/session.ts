import { createStore } from "zustand/vanilla";
import type { Article } from "@/lib/reader/types";

/** A Pick or Discard that can be undone; the same object marks its article as decided. */
export type DecideStep = { kind: "decide"; article: Article };
/** One undoable step: a hold remembers the hold order before it. */
export type Step = { kind: "hold"; held: string[] } | DecideStep;
export type Toast = { id: number; message: string };

/** What the user did this session; the Feed on screen is the server Feed seen through it. */
export type Session = {
  /** Bumped when the user changes, so writes started before can't touch the new session. */
  generation: number;
  /** Articles picked or discarded this session, each with the step that decided it. */
  decided: Record<string, DecideStep>;
  /** Articles undone this session, shown even when a refetch since dropped them from the server Feed. */
  undone: Record<string, Article>;
  /** Held article ids, oldest first; the order lives only for this session. */
  held: string[];
  /** Undo history, a stack with the latest step last. */
  history: Step[];
  toast: Toast | null;
};

export const session = createStore<Session>(() => ({
  generation: 0,
  decided: {},
  undone: {},
  held: [],
  history: [],
  toast: null,
}));
