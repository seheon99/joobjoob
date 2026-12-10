import { queueWrite, type WriteOutcome } from "./queue-write";
import { session } from "./session";
import { showFailure } from "./show-failure";
import { withoutDecision } from "./without-decision";

/**
 * Takes back the last step. Undoing a Pick or Discard returns the article to its server position and
 * writes it back to Received; if that write fails, the article leaves again and the step goes back on the history.
 */
export function undoLast(): Promise<WriteOutcome> | undefined {
  const step = session.getState().history.at(-1);
  if (!step) return undefined;
  if (step.kind === "hold") {
    session.setState(({ history }) => ({
      held: step.held,
      history: history.slice(0, -1),
    }));
    return undefined;
  }
  const { id } = step.article;
  session.setState(({ decided, history }) => ({
    decided: withoutDecision(decided, id),
    history: history.slice(0, -1),
  }));
  return queueWrite(id, "RECEIVED").then((outcome) => {
    if (outcome !== "failed") return outcome;
    // Unless the article was decided again meanwhile, it goes back to being decided.
    session.setState(({ decided, history }) =>
      Object.hasOwn(decided, id)
        ? {}
        : { decided: { ...decided, [id]: step }, history: [...history, step] },
    );
    showFailure();
    return outcome;
  });
}
