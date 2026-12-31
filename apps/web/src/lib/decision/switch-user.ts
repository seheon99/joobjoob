import { pendingWrites } from "./pending-writes";
import { session } from "./session";

/**
 * Starts a new session for another user: forgets decisions, Undo history, unanswered writes and the
 * toast, and refetches the Feed. Writes started before change nothing when they finish, and a later
 * `pagehide` can't send them with the new user's token.
 */
export function switchUser() {
  pendingWrites.clear();
  session.setState(({ generation }) => ({
    generation: generation + 1,
    decided: {},
    undone: {},
    history: [],
    toast: null,
    hiddenLibrary: {},
    restoredLibrary: {},
    libraryDiscard: null,
  }));
}
