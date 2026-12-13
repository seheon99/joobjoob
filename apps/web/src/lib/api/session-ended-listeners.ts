/** Who to tell when the stored session ended and a new guest token replaced it; see `onSessionEnded`. */
export const sessionEndedListeners = new Set<() => void>();
