import { create } from "zustand";

export type UnsubscribedFeed = { title: string; url: string };

/** The RSS feed just unsubscribed from, while its 해지 notice (with 되돌리기) is showing. */
export const useUnsubscribeNotice = create<{
  feed: UnsubscribedFeed | null;
  show: (feed: UnsubscribedFeed) => void;
  clear: () => void;
}>((set) => ({
  feed: null,
  show: (feed) => set({ feed }),
  clear: () => set({ feed: null }),
}));
