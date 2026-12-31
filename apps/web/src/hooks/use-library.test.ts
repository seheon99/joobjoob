// @vitest-environment jsdom
import assert from "node:assert/strict";
import { act, renderHook, waitFor } from "@testing-library/react";
import { createElement, type ReactNode } from "react";
import { SWRConfig } from "swr";
import { afterEach, beforeEach, test, vi } from "vitest";
import { TOKEN_KEY } from "@/lib/api/get-guest-token";
import { useLibraryDecision } from "@/lib/decision/use-library-decision";
import { useLibrary } from "./use-library";

let pathname = "/library";
vi.mock("next/navigation", () => ({ usePathname: () => pathname }));

const article = (id: string, decidedAt: string) => ({
  id,
  title: `Article ${id}`,
  summary: "Summary",
  url: `https://example.com/${id}`,
  imageUrl: null,
  publishedAt: "2026-11-21T00:00:00Z",
  ad: false,
  source: { kind: "newsletter", title: "Example Weekly" },
  decidedAt,
});

const library = {
  picked: [
    article("p2", "2026-12-09T02:00:00Z"),
    article("p1", "2026-12-09T01:00:00Z"),
  ],
  read: [article("r1", "2026-12-08T00:00:00Z")],
  discarded: [article("d1", "2026-12-07T00:00:00Z")],
};

/** A server whose Library holds `library`; it counts the Library reads. */
function stubServer() {
  const requests: { url: string; authorization: string | null }[] = [];
  vi.spyOn(globalThis, "fetch").mockImplementation((input, init = {}) => {
    requests.push({
      url: String(input),
      authorization: new Headers(init.headers).get("Authorization"),
    });
    return Promise.resolve(Response.json(library));
  });
  return requests;
}

const cache = () => {
  const provider = new Map();
  return ({ children }: { children: ReactNode }) =>
    createElement(
      SWRConfig,
      { value: { provider: () => provider, dedupingInterval: 0 } },
      children,
    );
};

beforeEach(() => {
  pathname = "/library";
  window.localStorage.setItem(TOKEN_KEY, "guest-token");
});

afterEach(() => {
  window.localStorage.clear();
});

test("the Library shows the server's three lists in the server's order", async () => {
  const requests = stubServer();
  const { result } = renderHook(() => useLibrary(), { wrapper: cache() });

  assert.equal(result.current.isLoading, true);
  assert.deepEqual(result.current.picked, []);
  await waitFor(() => assert.equal(result.current.isLoading, false));

  assert.deepEqual(result.current.picked, library.picked);
  assert.deepEqual(result.current.read, library.read);
  assert.deepEqual(result.current.discarded, library.discarded);
  assert.deepEqual(requests, [
    { url: "/v1/library", authorization: "Bearer guest-token" },
  ]);
});

test("the Library is read again each time it opens", async () => {
  const requests = stubServer();
  const wrapper = cache();
  const first = renderHook(() => useLibrary(), { wrapper });
  await waitFor(() => assert.equal(first.result.current.isLoading, false));
  first.unmount();

  const second = renderHook(() => useLibrary(), { wrapper });

  assert.deepEqual(second.result.current.picked, library.picked);
  await waitFor(() => assert.equal(requests.length, 2));
});

test("no Library request is made off /library", async () => {
  const requests = stubServer();
  pathname = "/";
  const { result } = renderHook(() => useLibrary(), { wrapper: cache() });

  await new Promise((resolve) => setTimeout(resolve, 20));
  assert.equal(requests.length, 0);
  assert.equal(result.current.isLoading, false);
  assert.deepEqual(result.current.picked, []);
});

test("a Library discard moves the row out of Picked, and Undo restores it", async () => {
  const writes: { state: string; resolve: (response: Response) => void }[] = [];
  vi.spyOn(globalThis, "fetch").mockImplementation((input, init = {}) => {
    if (String(input) === "/v1/library")
      return Promise.resolve(
        Response.json({
          ...library,
          picked: [article("p1", "2026-12-09T00:00:00Z")],
          read: [],
          discarded: [],
        }),
      );
    return new Promise((resolve) =>
      writes.push({ state: JSON.parse(String(init.body)).state, resolve }),
    );
  });
  const { result } = renderHook(
    () => ({ library: useLibrary(), decision: useLibraryDecision() }),
    { wrapper: cache() },
  );
  await waitFor(() => assert.equal(result.current.library.isLoading, false));

  act(() => result.current.decision.discard(result.current.library.picked[0]));
  assert.deepEqual(result.current.library.picked, []);
  assert.deepEqual(
    result.current.library.discarded.map(({ id }) => id),
    ["p1"],
  );
  await waitFor(() => assert.equal(writes.length, 1));
  await act(async () => writes[0].resolve(Response.json({})));

  act(() => result.current.decision.undo());
  assert.deepEqual(
    result.current.library.picked.map(({ id }) => id),
    ["p1"],
  );
  assert.deepEqual(result.current.library.discarded, []);
  await waitFor(() => assert.equal(writes.length, 2));
  assert.equal(writes[0].state, "DISCARDED");
  assert.equal(writes[1].state, "PICKED");
  await act(async () => writes[1].resolve(Response.json({})));
});
