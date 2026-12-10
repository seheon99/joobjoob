import { readerStore } from "@/stores/use-reader-store";
import { pendingWrites } from "./pending-writes";

/**
 * Forgets the reader's session state and unsent writes; called when the signed-in user changes,
 * so a later `pagehide` can't send the previous user's writes with the new user's token.
 */
export function resetReader() {
  readerStore.getState().reset();
  pendingWrites.clear();
}
