import type { ArticleState } from "@/lib/api/types";

/** An article's latest unanswered write, and whether it will have reached the server. */
export type PendingWrite = { state: ArticleState; succeeded: Promise<boolean> };

/** Unanswered state writes, sent or queued, one entry per article; kept in memory only. */
export const pendingWrites = new Map<string, PendingWrite>();
