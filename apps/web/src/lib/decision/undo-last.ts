import { queueWrite, type WriteOutcome } from "./queue-write";
import { session } from "./session";
import { showFailure } from "./show-failure";
import { withoutEntry } from "./without-entry";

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
  session.setState(({ decided, undone, history }) => ({
    decided: withoutEntry(decided, id),
    // Newest first: Undo runs in reverse, so this keeps several undone articles in their original order.
    undone: { [id]: step.article, ...undone },
    history: history.slice(0, -1),
  }));
  return queueWrite(id, "RECEIVED").then((outcome) => {
    if (outcome !== "failed") return outcome;
    // Unless the article was decided again meanwhile, it goes back to being decided.
    session.setState(({ decided, undone, history }) =>
      Object.hasOwn(decided, id)
        ? {}
        : {
            decided: { ...decided, [id]: step },
            undone: withoutEntry(undone, id),
            history: [...history, step],
          },
    );
    showFailure();
    return outcome;
  });
}
