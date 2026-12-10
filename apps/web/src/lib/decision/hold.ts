import { session } from "./session";

/** Moves an article to the back of the Feed for this session, without a write. */
export function hold(id: string) {
  session.setState(({ held, history }) => ({
    held: [...held.filter((h) => h !== id), id],
    history: [...history, { kind: "hold", held }],
  }));
}
