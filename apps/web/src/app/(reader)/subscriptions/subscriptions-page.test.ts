// @vitest-environment jsdom
import assert from "node:assert/strict";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
} from "@testing-library/react";
import { createElement } from "react";
import { SWRConfig } from "swr";
import { afterEach, test, vi } from "vitest";
import { TOKEN_KEY } from "@/lib/api/stored-token";
import Subscriptions from "./page";

vi.mock("next/navigation", () => ({ usePathname: () => "/subscriptions" }));

afterEach(() => {
  vi.unstubAllGlobals();
  cleanup();
  window.localStorage.clear();
});

test("the subscriptions screen, where guests sign in, links to the terms and the privacy policy", () => {
  vi.stubGlobal(
    "fetch",
    vi.fn(() => new Promise(() => {})),
  );
  const page = render(createElement(Subscriptions)).container;
  assert.ok(page.querySelector('a[href="/terms"]'));
  assert.ok(page.querySelector('a[href="/privacy"]'));
});

test("readers choose how much recommended RSS history to import and can unsubscribe and re-subscribe", async () => {
  window.localStorage.setItem(TOKEN_KEY, "reader");
  const source = {
    id: "rss-1",
    title: "Example RSS",
    url: "https://example.org/feed",
  };
  let subscribed = false;
  const requests: unknown[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      if (path === "/v1/rss-catalog") return Response.json({ feeds: [source] });
      if (path === "/v1/rss-subscriptions/preview") {
        return Response.json({
          ...source,
          maxLookbackDays: 7,
          articleAges: subscribed ? [] : [2, 7],
        });
      }
      if (path === "/v1/rss-subscriptions" && init?.method === "POST") {
        requests.push(JSON.parse(String(init.body)));
        subscribed = true;
        return Response.json(source, { status: 201 });
      }
      if (path === "/v1/rss-subscriptions/rss-1" && init?.method === "DELETE") {
        subscribed = false;
        return new Response(null, { status: 204 });
      }
      if (path === "/v1/rss-subscriptions") {
        return Response.json({ subscriptions: subscribed ? [source] : [] });
      }
      return new Response(null, { status: 500 });
    }),
  );
  render(
    createElement(
      SWRConfig,
      { value: { provider: () => new Map(), shouldRetryOnError: false } },
      createElement(Subscriptions),
    ),
  );

  fireEvent.click(
    await screen.findByRole("button", { name: "Example RSS 구독 설정" }),
  );
  const lookback = await screen.findByRole("slider", {
    name: "과거 소식 가져올 기간",
  });
  assert.equal((lookback as HTMLInputElement).value, "0");
  assert.ok(screen.getByText("가져올 소식 0개"));
  assert.deepEqual(requests, []);

  fireEvent.input(lookback, { target: { value: "2" } });
  assert.equal(screen.queryByText("가져올 소식 1개") !== null, true);
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "구독하기" }));
  });
  await act(async () => {
    fireEvent.click(
      screen.getByRole("button", { name: "Example RSS 구독 해지" }),
    );
  });
  assert.equal(
    screen.queryByRole("button", { name: "Example RSS 구독 해지" }) === null,
    true,
  );
  fireEvent.click(
    screen.getByRole("button", { name: "Example RSS 구독 설정" }),
  );
  fireEvent.click(await screen.findByRole("button", { name: "구독하기" }));
  await screen.findByRole("button", { name: "Example RSS 구독 해지" });

  assert.deepEqual(requests, [
    { url: source.url, lookbackDays: 2, expectedCount: 1 },
    { url: source.url, lookbackDays: 0, expectedCount: 0 },
  ]);
});
