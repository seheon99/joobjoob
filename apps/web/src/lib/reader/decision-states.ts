import type { ArticleState } from "@/lib/api/types";

/** The state the server stores for a Pick or a Discard. */
export const DECISION_STATES = {
  pick: "PICKED",
  discard: "DISCARDED",
} as const satisfies Record<string, ArticleState>;

/** A decision that changes the article's state; Hold only reorders the session. */
export type StateDecision = keyof typeof DECISION_STATES;
