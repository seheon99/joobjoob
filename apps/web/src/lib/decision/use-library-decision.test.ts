// @vitest-environment jsdom
import assert from "node:assert/strict";
import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, test, vi } from "vitest";
import { TOKEN_KEY } from "@/lib/api/get-guest-token";
import { switchUser } from "./switch-user";
import { useLibraryDecision } from "./use-library-decision";

const article = {
  id: "a",
  title: "First",
  summary: "Summary",
  url: "https://example.com/a",
  imageUrl: null,
  publishedAt: "2026-11-21T00:00:00Z",
  ad: false,
  source: { kind: "rss", title: "Example" },
  decidedAt: "2026-12-09T00:00:00Z",
};

beforeEach(() => {
  switchUser();
  window.localStorage.setItem(TOKEN_KEY, "guest-token");
});
afterEach(() => {
  window.localStorage.clear();
  vi.restoreAllMocks();
});

test("discard removes a Picked row immediately and undo restores Picked", async () => {
  const writes: {
    url: string;
    state: string;
    resolve: (r: Response) => void;
  }[] = [];
  vi.spyOn(globalThis, "fetch").mockImplementation(
    (input, init = {}) =>
      new Promise((resolve) =>
        writes.push({
          url: String(input),
          state: JSON.parse(String(init.body)).state,
          resolve,
        }),
      ),
  );
  const { result } = renderHook(() => useLibraryDecision());

  act(() => result.current.discard(article));
  assert.deepEqual(result.current.hiddenIds, ["a"]);
  await waitFor(() => assert.equal(writes.length, 1));
  assert.equal(writes[0].state, "DISCARDED");
  await act(async () => writes[0].resolve(Response.json({})));

  act(() => result.current.undo());
  assert.deepEqual(result.current.hiddenIds, []);
  await waitFor(() => assert.equal(writes.length, 2));
  assert.equal(writes[1].state, "PICKED");
  await act(async () => writes[1].resolve(Response.json({})));
});

test("a failed discard restores the Picked row", async () => {
  vi.spyOn(globalThis, "fetch").mockResolvedValue(
    new Response(null, { status: 500 }),
  );
  const { result } = renderHook(() => useLibraryDecision());

  act(() => result.current.discard(article));
  assert.deepEqual(result.current.hiddenIds, ["a"]);
  await waitFor(() => assert.deepEqual(result.current.hiddenIds, []));
});

test("after successive discards, undo restores only the latest article", async () => {
  const writes: { state: string; resolve: (r: Response) => void }[] = [];
  vi.spyOn(globalThis, "fetch").mockImplementation(
    (_input, init = {}) =>
      new Promise((resolve) =>
        writes.push({ state: JSON.parse(String(init.body)).state, resolve }),
      ),
  );
  const second = { ...article, id: "b", title: "Second" };
  const { result } = renderHook(() => useLibraryDecision());

  act(() => {
    result.current.discard(article);
    result.current.discard(second);
  });
  await waitFor(() => assert.equal(writes.length, 2));
  await act(async () => {
    writes[0].resolve(Response.json({}));
    writes[1].resolve(Response.json({}));
  });
  assert.deepEqual(result.current.hiddenIds.sort(), ["a", "b"]);

  act(() => result.current.undo());
  assert.deepEqual(result.current.hiddenIds, ["a"]);
  await waitFor(() => assert.equal(writes.length, 3));
  assert.equal(writes[2].state, "PICKED");
  await act(async () => writes[2].resolve(Response.json({})));
});

test("a failed Library undo returns the article to Discarded and reports the failure", async () => {
  const writes: { state: string; resolve: (r: Response) => void }[] = [];
  vi.spyOn(globalThis, "fetch").mockImplementation(
    (_input, init = {}) =>
      new Promise((resolve) =>
        writes.push({ state: JSON.parse(String(init.body)).state, resolve }),
      ),
  );
  const { result } = renderHook(() => useLibraryDecision());

  act(() => result.current.discard(article));
  await waitFor(() => assert.equal(writes.length, 1));
  await act(async () => writes[0].resolve(Response.json({})));
  await waitFor(() => assert.ok(result.current.libraryDiscard));

  act(() => result.current.undo());
  assert.deepEqual(
    result.current.restoredArticles.map(({ id }) => id),
    ["a"],
  );
  await waitFor(() => assert.equal(writes.length, 2));
  assert.equal(writes[1].state, "PICKED");
  await act(async () => writes[1].resolve(new Response(null, { status: 500 })));

  await waitFor(() => assert.deepEqual(result.current.hiddenIds, ["a"]));
  assert.deepEqual(result.current.restoredArticles, []);
  assert.match(result.current.toast?.message ?? "", /되돌렸어요/);
});
