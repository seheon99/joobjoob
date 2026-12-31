import type { Article } from "@/lib/reader/types";
import { queueWrite } from "./queue-write";
import { session } from "./session";
import { showFailure } from "./show-failure";
import { withoutEntry } from "./without-entry";

const UNDO_MS = 4000;
let libraryDiscardSequence = 0;
let timer: ReturnType<typeof setTimeout> | undefined;

/** Hides a Picked Library row now and persists its Discarded state. */
export function discardLibrary(article: Article) {
  const id = ++libraryDiscardSequence;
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
