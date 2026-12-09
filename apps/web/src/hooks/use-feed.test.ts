import assert from "node:assert/strict";
import { test, vi } from "vitest";
import { getFeed } from "@/lib/api/get-feed";
import { TOKEN_KEY } from "@/lib/api/get-guest-token";
import type { Decision } from "@/lib/reader/types";
import { arrangeFeed } from "@/stores/arrange-feed";
import { libraryGroups } from "@/stores/library-groups";
import { createReaderStore } from "@/stores/reader-store";

const storage = {
  getItem: (key: string) => (key === TOKEN_KEY ? "stored" : null),
  setItem: () => {},
};

const article = {
  id: "a",
  title: "First",
  summary: "Summary",
  url: "https://example.com/a",
  imageUrl: null,
  publishedAt: "2026-11-21T00:00:00Z",
  ad: false,
  source: { kind: "rss", title: "Example" },
};

test("the feed is read from /v1/feed with the guest token", async () => {
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValue(Response.json({ articles: [article] }));

  assert.deepEqual(await getFeed(storage), [article]);
  const [url, init] = fetchMock.mock.calls[0];
  assert.equal(url, "/v1/feed");
  assert.equal(
    new Headers(init?.headers).get("Authorization"),
    "Bearer stored",
  );
});

test("a failed feed request throws", async () => {
  vi.spyOn(globalThis, "fetch").mockResolvedValue(
    new Response(null, { status: 500 }),
  );

  await assert.rejects(getFeed(storage));
});

const articles = ["a", "b", "c"].map((id) => ({ ...article, id }));
const ids = (list: { id: string }[]) => list.map((a) => a.id);

function session() {
  const store = createReaderStore();
  const feed = () => arrangeFeed(articles, store.getState());
  const decide = (action: Decision, id: string) =>
    store.getState().decide(feed(), action, id);
  return { store, feed, decide };
}

test("picking and discarding take the article out of the feed into the library", () => {
  const { store, feed, decide } = session();

  assert.equal(decide("pick", "a"), true);
  assert.equal(decide("discard", "b"), true);

  assert.deepEqual(ids(feed()), ["c"]);
  const { picked, discarded } = libraryGroups(articles, store.getState());
  assert.deepEqual(ids(picked.map((e) => e.article)), ["a"]);
  assert.deepEqual(ids(discarded.map((e) => e.article)), ["b"]);
});

test("hold moves the article to the back of the feed without deciding", () => {
  const { store, feed, decide } = session();

  assert.equal(decide("hold", "a"), true);
  assert.equal(decide("hold", "b"), true);

  assert.deepEqual(ids(feed()), ["c", "a", "b"]);
  const { picked, discarded } = libraryGroups(articles, store.getState());
  assert.equal(picked.length + discarded.length, 0);
});

test("only the first article can be decided, and the last one cannot be held", () => {
  const { feed, decide } = session();

  assert.equal(decide("pick", "b"), false);
  decide("pick", "a");
  decide("pick", "b");
  assert.equal(decide("hold", "c"), false);
  assert.deepEqual(ids(feed()), ["c"]);
});

test("undo reverses the last decision", () => {
  const { store, feed, decide } = session();
  decide("hold", "a");
  decide("pick", "b");

  store.getState().undo();
  assert.deepEqual(ids(feed()), ["b", "c", "a"]);
  store.getState().undo();
  assert.deepEqual(ids(feed()), ["a", "b", "c"]);
  assert.equal(store.getState().history.length, 0);
});

test("reset forgets every decision, hold and undo step of the previous session", () => {
  const { store, feed, decide } = session();
  decide("pick", "a");
  decide("hold", "b");

  store.getState().reset();

  assert.deepEqual(ids(feed()), ["a", "b", "c"]);
  assert.equal(store.getState().history.length, 0);
});
