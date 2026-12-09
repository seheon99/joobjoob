import type { ArticleState } from "@/lib/api/types";

/** What a Pick or Discard is called in the session (`decided`) and on the server (`stored`). */
export const DECISION_STATES = {
  pick: { decided: "picked", stored: "PICKED" },
  discard: { decided: "discarded", stored: "DISCARDED" },
} as const satisfies Record<string, { decided: string; stored: ArticleState }>;

/** A decision that changes the article's state; Hold only reorders the session. */
export type StateDecision = keyof typeof DECISION_STATES;

/** A Pick or Discard as the session remembers it. */
export type DecidedState = (typeof DECISION_STATES)[StateDecision]["decided"];
