import { createStore } from "zustand/vanilla";
import type { Article } from "@/lib/reader/types";

/** A Pick or Discard that can be undone; the same object marks its article as decided. */
export type DecideStep = { article: Article };
export type Toast = { id: number; message: string };
export type LibraryDiscard = {
  article: Article;
  expiresAt: number;
  id: number;
};

/** What the user did this session; the Feed on screen is the server Feed seen through it. */
export type Session = {
  /** Bumped when the user changes, so writes started before can't touch the new session. */
  generation: number;
  /** Articles picked or discarded this session, each with the step that decided it. */
  decided: Record<string, DecideStep>;
  /** Articles undone this session, shown even when a refetch since dropped them from the server Feed. */
  undone: Record<string, Article>;
  /** Undo history, a stack with the latest step last. */
  history: DecideStep[];
  toast: Toast | null;
  /** Picked rows hidden while this session's Library discard writes are current. */
  hiddenLibrary: Record<string, Article>;
  /** Articles optimistically restored to Picked while the Library cache refreshes. */
  restoredLibrary: Record<string, Article>;
  /** The latest successful Library discard that can still be undone. */
  libraryDiscard: LibraryDiscard | null;
};

export const session = createStore<Session>(() => ({
  generation: 0,
  decided: {},
  undone: {},
  history: [],
  toast: null,
  hiddenLibrary: {},
  restoredLibrary: {},
  libraryDiscard: null,
}));
