---
status: accepted
supersedes: "spec #60, Implementation Decisions › Client feed state: SWR `mutate` with `optimisticData`, `rollbackOnError` and `revalidate: false`"
---

# The Feed on screen is derived from a session decision record, not SWR's optimistic data

> **Implemented in #83.** The Decision module lives in `apps/web/src/lib/decision`; only `useFeed()` and `switchUser()` are imported from outside it.

The web client's SWR cache holds only what the server returned for the Feed. What the user did this session lives in one in-memory record inside the Decision module: each Pick, Discard or Undo per article, with its write's status, plus the Hold order. The Feed on screen is derived from both: the server Feed, minus decided articles, with held articles moved to the back. A failed write removes only that article's entry, so the screen goes back to what the server holds.

This reverses spec #60's decision to run every swipe through SWR `mutate` with `optimisticData`, `rollbackOnError` and `revalidate: false`. That approach split optimistic state between SWR's cache and the reader store. Its rollback restores a whole-Feed snapshot, or skips the rollback when mutations overlap, so one failure during fast swiping could undo other articles' decisions (#81). It also needed hand-written repairs (`moveBack`, `forget`, `restore`) to keep the two in step.

## Considered Options

- **Keep SWR's optimistic API and wrap it in the Decision module:** rejected because the whole-cache rollback is the source of #81, and wrapping it hides the problem rather than removing it.
- **A client sequence number checked by the server, to order writes:** rejected (#80). Writes are ordered per article inside the Decision module instead, so the server keeps #65's rule that the latest arrival wins.

## Consequences

- An undone article reappears at its server position if it is in the latest server Feed. If a refetch has dropped it, it goes at the front of the Feed on screen, using the Article the session kept. Several undone articles keep their original order. Once the article is in the server Feed again, the server's order applies.
- Swipes still change the screen instantly. Nothing waits for the server.
- The `pagehide` flush sends only the latest pending state per article, as a best effort. Without server sequence numbers it can't be ordered against requests already in flight.
- A network error counts as a failure even though the server may have committed the write. That uncertainty is accepted, and reconciling it is out of scope.
