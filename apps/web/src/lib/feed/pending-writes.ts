import type { ArticleState } from "@/lib/api/types";

export type PendingWrite = { articleId: string; state: ArticleState };

/** State writes sent but not yet answered, oldest first; kept in memory only. */
export const pendingWrites = new Set<PendingWrite>();
