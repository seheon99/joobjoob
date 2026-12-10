import type { ArticleState } from "@/lib/api/types";
import type { Article } from "@/lib/reader/types";
import { queueWrite } from "./queue-write";
import { type DecideStep, session } from "./session";
import { showFailure } from "./show-failure";
import { withoutEntry } from "./without-entry";

/** Picks or discards `article`: it leaves the Feed now, and comes back only if its write fails. */
export function decide(article: Article, state: ArticleState) {
  const step: DecideStep = { kind: "decide", article };
  session.setState(({ decided, undone, history }) => ({
    decided: { ...decided, [article.id]: step },
    undone: withoutEntry(undone, article.id),
    history: [...history, step],
  }));
  void queueWrite(article.id, state).then((outcome) => {
    if (outcome !== "failed") return;
    // Only this decision goes; a later decision about the same article stays.
    session.setState(({ decided, history }) => ({
      decided:
        decided[article.id] === step
          ? withoutEntry(decided, article.id)
          : decided,
      history: history.filter((s) => s !== step),
    }));
    showFailure();
  });
}
