import { queueWrite } from "./queue-write";
import { session } from "./session";
import { showFailure } from "./show-failure";
import { withoutEntry } from "./without-entry";

/** Restores the latest eligible Library discard to Picked. */
export function undoLibraryDiscard() {
  const discard = session.getState().libraryDiscard;
  if (!discard || discard.expiresAt < Date.now()) return;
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
