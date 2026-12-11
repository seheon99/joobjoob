import type { ArticleState } from "@/lib/api/types";
import type { Decision } from "@/lib/reader/types";

/** The state the server stores for a Pick or a Discard. */
export const DECISION_STATES = {
  pick: "PICKED",
  discard: "DISCARDED",
} as const satisfies Record<Decision, ArticleState>;
