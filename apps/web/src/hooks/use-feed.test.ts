// @vitest-environment jsdom
import assert from "node:assert/strict";
import { act, renderHook, waitFor } from "@testing-library/react";
import { createElement, type ReactNode } from "react";
import { SWRConfig } from "swr";
import { afterEach, beforeEach, test, vi } from "vitest";
import { getFeed } from "@/lib/api/get-feed";
import { TOKEN_KEY } from "@/lib/api/get-guest-token";
import { pendingWrites } from "@/lib/feed/pending-writes";
import { resetReader } from "@/lib/feed/reset-reader";
import { readerStore } from "@/stores/use-reader-store";
import { useFeed } from "./use-feed";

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

type Write = {
  url: string;
  init: RequestInit;
  respond: (response: Response) => void;
  fail: () => void;
};

/** A server whose feed holds a, b and c, and whose state writes wait until the test answers them. */
function stubServer() {
  const writes: Write[] = [];
  let feedReads = 0;
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockImplementation((input, init = {}) => {
      const url = String(input);
      if (url === "/v1/feed") {
        feedReads++;
        return Promise.resolve(Response.json({ articles }));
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
  return { writes, sent, feedReads: () => feedReads, fetchMock };
}

const ok = (articleId: string, state: string) =>
  Response.json({ articleId, state, changedAt: "2026-12-09T00:00:00Z" });

async function renderFeed() {
  const wrapper = ({ children }: { children: ReactNode }) =>
    createElement(
      SWRConfig,
      { value: { provider: () => new Map(), dedupingInterval: 0 } },
      children,
    );
  const hook = renderHook(() => useFeed(), { wrapper });
  await waitFor(() => assert.equal(hook.result.current.feed.length, 3));
  return hook;
}

beforeEach(() => {
  readerStore.getState().reset();
  pendingWrites.clear();
  window.localStorage.setItem(TOKEN_KEY, "guest-token");
});

afterEach(() => {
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

test("undo during a pending pick sends a second write and puts the article back", async () => {
  const server = stubServer();
  const { result } = await renderFeed();

  act(() => {
    result.current.choose("pick", "a");
  });
  assert.equal(result.current.canUndo, true);
  act(() => result.current.undo());

  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
  assert.equal(result.current.canUndo, false);
  await waitFor(() => assert.equal(server.writes.length, 2));
  assert.deepEqual(
    server.sent().map((w) => [w.url, w.state]),
    [
      ["/v1/articles/a/state", "PICKED"],
      ["/v1/articles/a/state", "RECEIVED"],
    ],
  );

  await act(async () => {
    server.writes[0].respond(ok("a", "PICKED"));
    server.writes[1].respond(ok("a", "RECEIVED"));
  });
  assert.deepEqual(ids(result.current.feed), ["a", "b", "c"]);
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

  act(() => resetReader());
  window.localStorage.setItem(TOKEN_KEY, "account-token");
  window.dispatchEvent(new Event("pagehide"));

  await new Promise((resolve) => setTimeout(resolve, 20));
  assert.equal(server.writes.length, 1);
  assert.equal(result.current.canUndo, false);
});

test("hold moves the article to the back without a write, and undo brings it forward", async () => {
  const server = stubServer();
  const { result } = await renderFeed();

  act(() => {
    result.current.choose("hold", "a");
  });
  act(() => {
    result.current.choose("hold", "b");
  });
  assert.deepEqual(ids(result.current.feed), ["c", "a", "b"]);

  act(() => result.current.undo());
  assert.deepEqual(ids(result.current.feed), ["b", "c", "a"]);
  await new Promise((resolve) => setTimeout(resolve, 20));
  assert.equal(server.writes.length, 0);
});

test("only the first article can be decided, and the last one cannot be held", async () => {
  stubServer();
  const { result } = await renderFeed();

  assert.equal(result.current.choose("pick", "b"), false);
  act(() => {
    result.current.choose("pick", "a");
  });
  act(() => {
    result.current.choose("discard", "b");
  });
  let held = true;
  act(() => {
    held = result.current.choose("hold", "c");
  });
  assert.equal(held, false);
  assert.deepEqual(ids(result.current.feed), ["c"]);
});
