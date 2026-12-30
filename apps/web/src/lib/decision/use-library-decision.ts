"use client";
import { useStore } from "zustand";
import type { Article } from "@/lib/reader/types";
import {
  discardLibrary,
  expireLibraryDiscard,
  undoLibraryDiscard,
} from "./discard-library";
import { session } from "./session";

/** Library-specific Discard and Undo state, separate from Feed Undo's Received transition. */
export function useLibraryDecision() {
  const hiddenLibrary = useStore(session, (s) => s.hiddenLibrary);
  const restoredLibrary = useStore(session, (s) => s.restoredLibrary);
  const libraryDiscard = useStore(session, (s) => s.libraryDiscard);
  return {
    hiddenIds: Object.keys(hiddenLibrary),
    hiddenArticles: Object.values(hiddenLibrary),
    restoredArticles: Object.values(restoredLibrary),
    libraryDiscard,
    discard: (article: Article) => discardLibrary(article),
    undo: undoLibraryDiscard,
    expire: expireLibraryDiscard,
  };
}
