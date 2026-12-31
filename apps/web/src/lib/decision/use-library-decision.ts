"use client";
import { useStore } from "zustand";
import type { Article } from "@/lib/reader/types";
import { discardLibrary } from "./discard-library";
import { dismissToast } from "./dismiss-toast";
import { expireLibraryDiscard } from "./expire-library-discard";
import { session } from "./session";
import { undoLibraryDiscard } from "./undo-library-discard";

/** Library-specific Discard and Undo state, separate from Feed Undo's Received transition. */
export function useLibraryDecision() {
  const hiddenLibrary = useStore(session, (s) => s.hiddenLibrary);
  const restoredLibrary = useStore(session, (s) => s.restoredLibrary);
  const libraryDiscard = useStore(session, (s) => s.libraryDiscard);
  const toast = useStore(session, (s) => s.toast);
  return {
    hiddenIds: Object.keys(hiddenLibrary),
    hiddenArticles: Object.values(hiddenLibrary),
    restoredArticles: Object.values(restoredLibrary),
    libraryDiscard,
    toast,
    dismissToast,
    discard: (article: Article) => discardLibrary(article),
    undo: undoLibraryDiscard,
    expire: expireLibraryDiscard,
  };
}
