// @vitest-environment jsdom
import assert from "node:assert/strict";
import { act, cleanup, renderHook, waitFor } from "@testing-library/react";
import { createElement, type ReactNode } from "react";
import { SWRConfig } from "swr";
import { afterEach, beforeEach, test, vi } from "vitest";
import { getFeed } from "@/lib/api/get-feed";
import { TOKEN_KEY } from "@/lib/api/get-guest-token";
import { switchUser } from "./switch-user";
import { useFeed } from "./use-feed";

const storage = {
  getItem: (key: string) => (key === TOKEN_KEY ? "stored" : null),
  setItem: () => {},
  removeItem: () => {},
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

type Write = {
  url: string;
  init: RequestInit;
  respond: (response: Response) => void;
  fail: () => void;
};

/** A server whose feed holds a, b and c (until `serve` changes it), and whose state writes wait until the test answers them. */
function stubServer(rssFeedId?: string) {
  const writes: Write[] = [];
  let feedReads = 0;
  let subscribed = rssFeedId !== undefined;
  const fixture = rssFeedId
    ? articles.map((item) =>
        item.id === "a"
          ? { ...item, source: { ...item.source, feedId: rssFeedId } }
          : item,
      )
    : articles;
  let feed = fixture;
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockImplementation((input, init = {}) => {
      const url = String(input);
      if (url === "/v1/feed") {
        feedReads++;
        return Promise.resolve(Response.json({ articles: feed }));
      }
      if (url === "/v1/rss-subscriptions") {
        return Promise.resolve(
          Response.json({
            subscriptions: subscribed
              ? [
                  {
                    id: rssFeedId,
                    title: "Example",
                    url: "https://example.com/rss",
                  },
                ]
              : [],
          }),
        );
      }
      return new Promise((resolve, reject) =>
        writes.push({
          url,
          init,
          respond: resolve,
          fail: () => reject(new TypeError("Failed to fetch")),
        }),
      );
    });
  const sent = () =>
    writes.map((w) => ({
      url: w.url,
      method: w.init.method,
      state: JSON.parse(String(w.init.body)).state,
      keepalive: w.init.keepalive ?? false,
      authorization: new Headers(w.init.headers).get("Authorization"),
    }));
  const serve = (ids: string[]) => {
    feed = fixture
      .filter((a) => ids.includes(a.id))
      .sort((x, y) => ids.indexOf(x.id) - ids.indexOf(y.id));
  };
  return {
    writes,
    sent,
    feedReads: () => feedReads,
    serve,
    fetchMock,
    unsubscribe: () => {
      subscribed = false;
      serve(["b", "c"]);
    },
  };
}

const ok = (articleId: string, state: string) =>
  Response.json({ articleId, state, changedAt: "2026-12-09T00:00:00Z" });

async function renderFeed() {
  const wrapper = ({ children }: { children: ReactNode }) =>
    createElement(
      SWRConfig,
      {
        value: {
          provider: () => new Map(),
          dedupingInterval: 0,
          focusThrottleInterval: 0,
        },
      },
      children,
    );
  const hook = renderHook(() => useFeed(), { wrapper });
  await waitFor(() => assert.equal(hook.result.current.feed.length, 3));
  return hook;
}

beforeEach(() => {
  switchUser();
  window.localStorage.setItem(TOKEN_KEY, "guest-token");
});

afterEach(() => {
  cleanup();
  window.localStorage.clear();
});

test("a pick takes the article out of the feed before the write resolves", async () => {
  const server = stubServer();
  const { result } = await renderFeed();

  act(() => {
    result.current.choose("pick", "a");
  });

  assert.deepEqual(ids(result.current.feed), ["b", "c"]);
  await waitFor(() => assert.equal(server.writes.length, 1));
  assert.deepEqual(server.sent(), [
    {
      url: "/v1/articles/a/state",
      method: "PUT",
      state: "PICKED",
      keepalive: false,
      authorization: "Bearer guest-token",
    },
  ]);

  await act(async () => server.writes[0].respond(ok("a", "PICKED")));
  assert.deepEqual(ids(result.current.feed), ["b", "c"]);
  assert.equal(server.feedReads(), 1);
});

for (const [why, answer] of [
  [
    "the server refuses it",
    (w: Write) => w.respond(new Response(null, { status: 500 })),
  ],
  ["the network fails", (w: Write) => w.fail()],
] as const)
  test(`a write is reverted with a toast and not retried when ${why}`, async () => {
    const server = stubServer();
    const { result } = await renderFeed();

    act(() => {
      result.current.choose("discard", "a");
    });
    await waitFor(() => assert.equal(server.writes.length, 1));
    assert.equal(server.sent()[0].state, "DISCARDED");
    await act(async () => answer(server.writes[0]));

    await waitFor(() =>
      assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]),
    );
    assert.match(result.current.toast?.message ?? "", /되돌렸어요/);
    await new Promise((resolve) => setTimeout(resolve, 50));
    assert.equal(server.writes.length, 1);
    assert.equal(server.feedReads(), 1);
  });

test("undo during a pending pick puts the article back, and its write waits until the pick's write resolves", async () => {
  const server = stubServer();
  const { result } = await renderFeed();

  act(() => {
    result.current.choose("pick", "a");
  });
  assert.equal(result.current.canUndo, true);
  act(() => result.current.undo());

  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
  assert.equal(result.current.canUndo, false);
  await waitFor(() => assert.equal(server.writes.length, 1));
  await new Promise((resolve) => setTimeout(resolve, 20));
  assert.equal(server.writes.length, 1);

  await act(async () => server.writes[0].respond(ok("a", "PICKED")));
  await waitFor(() => assert.equal(server.writes.length, 2));
  assert.deepEqual(
    server.sent().map((w) => [w.url, w.state]),
    [
      ["/v1/articles/a/state", "PICKED"],
      ["/v1/articles/a/state", "RECEIVED"],
    ],
  );

  await act(async () => server.writes[1].respond(ok("a", "RECEIVED")));
  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
  assert.equal(result.current.toast, null);
  assert.equal(server.feedReads(), 1);
});

test("pending writes are sent again with keepalive and the guest token on pagehide", async () => {
  const server = stubServer();
  const { result } = await renderFeed();
  act(() => {
    result.current.choose("pick", "a");
  });
  act(() => {
    result.current.choose("discard", "b");
  });
  await waitFor(() => assert.equal(server.writes.length, 2));
  await act(async () => server.writes[0].respond(ok("a", "PICKED")));

  window.dispatchEvent(new Event("pagehide"));

  await waitFor(() => assert.equal(server.writes.length, 3));
  assert.deepEqual(server.sent()[2], {
    url: "/v1/articles/b/state",
    method: "PUT",
    state: "DISCARDED",
    keepalive: true,
    authorization: "Bearer guest-token",
  });
});

test("a reset on sign-in or logout drops the previous user's pending writes", async () => {
  const server = stubServer();
  const { result } = await renderFeed();
  act(() => {
    result.current.choose("pick", "a");
  });
  await waitFor(() => assert.equal(server.writes.length, 1));

  act(() => switchUser());
  window.localStorage.setItem(TOKEN_KEY, "account-token");
  window.dispatchEvent(new Event("pagehide"));

  await new Promise((resolve) => setTimeout(resolve, 20));
  assert.equal(server.writes.length, 1);
  assert.equal(result.current.canUndo, false);
});

test("only the first article can be decided", async () => {
  const server = stubServer();
  const { result } = await renderFeed();

  assert.equal(result.current.choose("pick", "b"), false);
  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
  assert.equal(result.current.canUndo, false);
  assert.equal(server.writes.length, 0);
});

test("with three overlapping writes, the one that fails brings back only its article", async () => {
  const server = stubServer();
  const { result } = await renderFeed();
  for (const [action, id] of [
    ["pick", "a"],
    ["discard", "b"],
    ["pick", "c"],
  ] as const)
    act(() => {
      result.current.choose(action, id);
    });
  await waitFor(() => assert.equal(server.writes.length, 3));

  await act(async () => {
    server.writes[1].respond(new Response(null, { status: 500 }));
  });
  await act(async () => {
    server.writes[0].respond(ok("a", "PICKED"));
    server.writes[2].respond(ok("c", "PICKED"));
  });

  await waitFor(() => assert.deepEqual(ids(result.current.feed), ["b"]));
  assert.match(result.current.toast?.message ?? "", /되돌렸어요/);
  assert.equal(result.current.canUndo, true);
});

test("the pagehide flush sends only the latest pending state per article", async () => {
  const server = stubServer();
  const { result } = await renderFeed();
  act(() => {
    result.current.choose("pick", "a");
  });
  act(() => result.current.undo());
  await waitFor(() => assert.equal(server.writes.length, 1));

  window.dispatchEvent(new Event("pagehide"));

  await waitFor(() => assert.equal(server.writes.length, 2));
  await new Promise((resolve) => setTimeout(resolve, 20));
  assert.deepEqual(
    server.sent().map((w) => [w.url, w.state, w.keepalive]),
    [
      ["/v1/articles/a/state", "PICKED", false],
      ["/v1/articles/a/state", "RECEIVED", true],
    ],
  );
});

test("a write that fails after switchUser() leaves the new session's Feed, Undo history and toast unchanged", async () => {
  const server = stubServer();
  const { result } = await renderFeed();
  act(() => {
    result.current.choose("pick", "a");
  });
  await waitFor(() => assert.equal(server.writes.length, 1));

  act(() => switchUser());
  await waitFor(() => assert.equal(server.feedReads(), 2));
  await waitFor(() =>
    assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]),
  );
  act(() => {
    result.current.choose("pick", "a");
  });
  // The new session's write isn't queued behind the previous user's.
  await waitFor(() => assert.equal(server.writes.length, 2));
  await act(async () => server.writes[0].fail());
  await new Promise((resolve) => setTimeout(resolve, 20));

  assert.deepEqual(ids(result.current.feed), ["b", "c"]);
  assert.equal(result.current.toast, null);
  act(() => result.current.undo());
  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
  assert.equal(result.current.canUndo, false);
});

test("a queued undo is dropped when its pick fails, and no RECEIVED request is sent", async () => {
  const server = stubServer();
  const { result } = await renderFeed();
  act(() => {
    result.current.choose("pick", "a");
  });
  act(() => result.current.undo());
  await waitFor(() => assert.equal(server.writes.length, 1));

  await act(async () => server.writes[0].fail());
  await new Promise((resolve) => setTimeout(resolve, 20));

  assert.deepEqual(
    server.sent().map((w) => w.state),
    ["PICKED"],
  );
  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
  assert.equal(result.current.canUndo, false);
  assert.match(result.current.toast?.message ?? "", /되돌렸어요/);
});

test("a failed undo takes the article out of the feed again, and undo can run again", async () => {
  const server = stubServer();
  const { result } = await renderFeed();
  act(() => {
    result.current.choose("pick", "a");
  });
  await waitFor(() => assert.equal(server.writes.length, 1));
  await act(async () => server.writes[0].respond(ok("a", "PICKED")));

  act(() => result.current.undo());
  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
  await waitFor(() => assert.equal(server.writes.length, 2));
  await act(async () =>
    server.writes[1].respond(new Response(null, { status: 503 })),
  );

  await waitFor(() => assert.deepEqual(ids(result.current.feed), ["b", "c"]));
  assert.equal(result.current.canUndo, true);
  assert.match(result.current.toast?.message ?? "", /되돌렸어요/);

  act(() => result.current.undo());
  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
  await waitFor(() => assert.equal(server.writes.length, 3));
  assert.equal(server.sent()[2].state, "RECEIVED");
  await act(async () => server.writes[2].respond(ok("a", "RECEIVED")));
  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
  assert.equal(result.current.canUndo, false);
});

test("an undone article reappears in its server position, not at the front", async () => {
  const server = stubServer();
  const { result } = await renderFeed();
  act(() => {
    result.current.choose("pick", "a");
  });
  act(() => {
    result.current.choose("pick", "b");
  });
  await waitFor(() => assert.equal(server.writes.length, 2));
  await act(async () => server.writes[1].respond(ok("b", "PICKED")));
  // The server Feed is a, b, c; a's failed write brings it back ahead of c.
  await act(async () => server.writes[0].fail());
  await waitFor(() => assert.deepEqual(ids(result.current.feed), ["a", "c"]));

  act(() => result.current.undo());

  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
});

test("undoing several picks a refetch dropped restores their original feed order", async () => {
  const server = stubServer();
  const { result } = await renderFeed();
  act(() => {
    result.current.choose("pick", "a");
  });
  act(() => {
    result.current.choose("pick", "b");
  });
  await waitFor(() => assert.equal(server.writes.length, 2));
  await act(async () => server.writes[0].respond(ok("a", "PICKED")));
  await act(async () => server.writes[1].respond(ok("b", "PICKED")));
  // Coming back to the tab refetches the Feed, which now has only c.
  server.serve(["c"]);
  act(() => {
    window.dispatchEvent(new Event("focus"));
  });
  await waitFor(() => assert.equal(server.feedReads(), 2));

  act(() => result.current.undo());
  act(() => result.current.undo());

  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
});

test("undoing a pick that a refetch dropped from the server feed puts the article back first", async () => {
  const server = stubServer();
  const { result } = await renderFeed();
  act(() => {
    result.current.choose("pick", "a");
  });
  await waitFor(() => assert.equal(server.writes.length, 1));
  await act(async () => server.writes[0].respond(ok("a", "PICKED")));
  // Coming back to the tab refetches the Feed, which no longer has a.
  server.serve(["b", "c"]);
  act(() => {
    window.dispatchEvent(new Event("focus"));
  });
  await waitFor(() => assert.equal(server.feedReads(), 2));

  act(() => result.current.undo());

  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
  await waitFor(() => assert.equal(server.writes.length, 2));
  assert.equal(server.sent()[1].state, "RECEIVED");
  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
  // Once the server Feed has it again, it is shown once, at its server position.
  server.serve(["b", "a", "c"]);
  await act(async () => server.writes[1].respond(ok("a", "RECEIVED")));
  act(() => {
    window.dispatchEvent(new Event("focus"));
  });
  await waitFor(() => assert.equal(server.feedReads(), 3));
  await waitFor(() =>
    assert.deepEqual(ids(result.current.feed), ["b", "a", "c"]),
  );
});

test("an undone RSS article stays hidden after its subscription ends", async () => {
  const server = stubServer("rss-1");
  const { result } = await renderFeed();
  act(() => {
    result.current.choose("pick", "a");
  });
  await waitFor(() => assert.equal(server.writes.length, 1));
  await act(async () => server.writes[0].respond(ok("a", "PICKED")));
  act(() => result.current.undo());
  await waitFor(() => assert.equal(server.writes.length, 2));
  await act(async () => server.writes[1].respond(ok("a", "RECEIVED")));
  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);

  server.unsubscribe();
  act(() => window.dispatchEvent(new Event("focus")));
  await waitFor(() => assert.deepEqual(ids(result.current.feed), ["b", "c"]));
});
