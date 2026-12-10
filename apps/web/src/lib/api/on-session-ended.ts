import { sessionEndedListeners } from "./session-ended-listeners";

/**
 * Calls `listener` when the stored session turns out to have ended (expired, revoked, or the user withdrew on
 * another device) and a new guest token replaced it. Returns the unsubscribe function.
 */
export function onSessionEnded(listener: () => void): () => void {
  sessionEndedListeners.add(listener);
  return () => void sessionEndedListeners.delete(listener);
}
