import type { Article } from "@/lib/reader/types";
import { queueWrite } from "./queue-write";
import { session } from "./session";
import { showFailure } from "./show-failure";
import { withoutEntry } from "./without-entry";

const UNDO_MS = 4000;
let discardId = 0;
let timer: ReturnType<typeof setTimeout> | undefined;

/** Hides a Picked Library row now and persists its Discarded state. */
export function discardLibrary(article: Article) {
  const id = ++discardId;
  session.setState(({ hiddenLibrary, restoredLibrary }) => ({
    hiddenLibrary: { ...hiddenLibrary, [article.id]: article },
    restoredLibrary: withoutEntry(restoredLibrary, article.id),
  }));
  void queueWrite(article.id, "DISCARDED").then((outcome) => {
    if (outcome === "failed" || outcome === "dropped") {
      session.setState(({ hiddenLibrary }) => ({
        hiddenLibrary: withoutEntry(hiddenLibrary, article.id),
      }));
      showFailure();
      return;
    }
    if (outcome !== "succeeded") return;
    const discard = { article, id, expiresAt: Date.now() + UNDO_MS };
    if ((session.getState().libraryDiscard?.id ?? 0) > id) return;
    session.setState({ libraryDiscard: discard });
    clearTimeout(timer);
    timer = setTimeout(() => {
      if (session.getState().libraryDiscard?.id === id)
        session.setState({ libraryDiscard: null });
    }, UNDO_MS);
  });
}

/** Restores the latest eligible Library discard to Picked. */
export function undoLibraryDiscard() {
  const discard = session.getState().libraryDiscard;
  if (!discard || discard.expiresAt < Date.now()) return;
  clearTimeout(timer);
  session.setState(({ hiddenLibrary, restoredLibrary }) => ({
    libraryDiscard: null,
    hiddenLibrary: withoutEntry(hiddenLibrary, discard.article.id),
    restoredLibrary: {
      ...restoredLibrary,
      [discard.article.id]: discard.article,
    },
  }));
  void queueWrite(discard.article.id, "PICKED").then((outcome) => {
    if (outcome !== "failed" && outcome !== "dropped") return;
    session.setState(({ hiddenLibrary, restoredLibrary }) => ({
      restoredLibrary: withoutEntry(restoredLibrary, discard.article.id),
      hiddenLibrary: {
        ...hiddenLibrary,
        [discard.article.id]: discard.article,
      },
    }));
    showFailure();
  });
}

export function expireLibraryDiscard(id: number) {
  if (session.getState().libraryDiscard?.id === id)
    session.setState({ libraryDiscard: null });
}
