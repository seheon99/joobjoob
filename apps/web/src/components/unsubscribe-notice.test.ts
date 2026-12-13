// @vitest-environment jsdom
import assert from "node:assert/strict";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
} from "@testing-library/react";
import { createElement, Fragment } from "react";
import { SWRConfig } from "swr";
import { afterEach, test, vi } from "vitest";
import { RssUnsubscribeButton } from "@/components/rss-unsubscribe-button";
import { UnsubscribeNotice } from "@/components/unsubscribe-notice";
import { TOKEN_KEY } from "@/lib/api/stored-token";
import { useUnsubscribeNotice } from "@/lib/rss/use-unsubscribe-notice";

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
  cleanup();
  useUnsubscribeNotice.getState().clear();
  window.localStorage.clear();
});

function renderButton() {
  window.localStorage.setItem(TOKEN_KEY, "reader");
  const requests: { method: string; path: string; body?: unknown }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      requests.push({
        method,
        path,
        body: init?.body ? JSON.parse(String(init.body)) : undefined,
      });
      if (method === "DELETE") return new Response(null, { status: 204 });
      if (method === "POST")
        return Response.json(
          { url: "https://example.org/feed", title: "Example RSS" },
          { status: 201 },
        );
      return Response.json({ subscriptions: [], articles: [] });
    }),
  );
  render(
    createElement(
      SWRConfig,
      { value: { provider: () => new Map() } },
      createElement(
        Fragment,
        null,
        createElement(RssUnsubscribeButton, {
          id: "rss-1",
          title: "Example RSS",
          url: "https://example.org/feed",
          onError: () => {},
        }),
        createElement(UnsubscribeNotice),
      ),
    ),
  );
  return requests;
}

test("unsubscribing shows a notice whose 되돌리기 subscribes again without importing past articles", async () => {
  const requests = renderButton();
  await act(async () => {
    fireEvent.click(
      screen.getByRole("button", { name: "Example RSS 구독 해지" }),
    );
  });
  assert.ok(await screen.findByText("Example RSS 구독을 해지했어요"));

  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "되돌리기" }));
  });

  assert.equal(screen.queryByText("Example RSS 구독을 해지했어요"), null);
  assert.deepEqual(
    requests.filter((r) => r.method !== "GET"),
    [
      {
        method: "DELETE",
        path: "/v1/rss-subscriptions/rss-1",
        body: undefined,
      },
      {
        method: "POST",
        path: "/v1/rss-subscriptions",
        body: { url: "https://example.org/feed", importCount: 0 },
      },
    ],
  );
});

test("the notice goes away on its own after a few seconds", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  renderButton();
  await act(async () => {
    fireEvent.click(
      screen.getByRole("button", { name: "Example RSS 구독 해지" }),
    );
  });
  assert.ok(await screen.findByText("Example RSS 구독을 해지했어요"));

  await act(async () => {
    vi.advanceTimersByTime(5000);
  });

  assert.equal(screen.queryByText("Example RSS 구독을 해지했어요"), null);
});
