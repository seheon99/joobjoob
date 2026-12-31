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
import { TOKEN_KEY } from "@/lib/api/stored-token";
import { useUnsubscribeNotice } from "@/lib/rss/use-unsubscribe-notice";
import { RssSubscriptionsSection } from "./rss-subscriptions-section";
import { SubscriptionSection } from "./subscription-section";
import { UnsubscribeNotice } from "./unsubscribe-notice";

const rssSource = {
  id: "rss-1",
  title: "Example RSS",
  url: "https://example.org/feed",
};

function swipe(row: HTMLElement, distance: number) {
  fireEvent.pointerDown(row, {
    pointerId: 1,
    pointerType: "touch",
    clientX: 120,
    clientY: 100,
  });
  fireEvent.pointerMove(row, {
    pointerId: 1,
    pointerType: "touch",
    clientX: 120 - distance,
    clientY: 100,
  });
  fireEvent.pointerUp(row, {
    pointerId: 1,
    pointerType: "touch",
    clientX: 120 - distance,
    clientY: 100,
  });
}

function renderRss(options: { fail?: boolean; hold?: Promise<void> } = {}) {
  window.localStorage.setItem(TOKEN_KEY, "reader");
  let subscribed = true;
  const methods: string[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      methods.push(`${method} ${path}`);
      if (path === "/v1/rss-subscriptions" && method === "GET") {
        return Response.json({ subscriptions: subscribed ? [rssSource] : [] });
      }
      if (path === "/v1/rss-subscriptions/rss-1" && method === "DELETE") {
        await options.hold;
        if (options.fail) {
          return Response.json(
            { detail: "RSS 구독을 해지하지 못했어요." },
            { status: 500 },
          );
        }
        subscribed = false;
        return new Response(null, { status: 204 });
      }
      if (path === "/v1/rss-subscriptions" && method === "POST") {
        subscribed = true;
        return Response.json(rssSource, { status: 201 });
      }
      return new Response(null, { status: 500 });
    }),
  );
  render(
    createElement(
      SWRConfig,
      { value: { provider: () => new Map(), shouldRetryOnError: false } },
      createElement(
        Fragment,
        null,
        createElement(RssSubscriptionsSection),
        createElement(UnsubscribeNotice),
      ),
    ),
  );
  return methods;
}

function renderNewsletter(
  actions: Array<"RETRY" | "UNSUBSCRIBE"> = ["UNSUBSCRIBE"],
) {
  window.localStorage.setItem(TOKEN_KEY, "reader");
  const methods: string[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      methods.push(`${method} ${path}`);
      if (path === "/v1/subscriptions" && method === "GET") {
        return Response.json({
          subscriptions: [
            {
              kind: "NEWSLETTER",
              newsletterId: "letter-1",
              name: "Example Letter",
              state: "ACTIVE",
              lastError: null,
              latestLetterAt: null,
              unsubscribeUrl: "https://publisher.example/unsubscribe",
              actions,
              signup: null,
            },
          ],
        });
      }
      if (path.endsWith("/unsubscribed") && method === "POST") {
        return Response.json({ state: "UNSUBSCRIBED" });
      }
      return new Response(null, { status: 500 });
    }),
  );
  render(
    createElement(
      SWRConfig,
      { value: { provider: () => new Map(), shouldRetryOnError: false } },
      createElement(SubscriptionSection),
    ),
  );
  return methods;
}

afterEach(() => {
  vi.unstubAllGlobals();
  cleanup();
  window.localStorage.clear();
  useUnsubscribeNotice.getState().clear();
});

test("a short RSS swipe reveals a named action that unsubscribes", async () => {
  const methods = renderRss();
  const row = await screen.findByRole("listitem");
  swipe(row, 60);

  await act(async () => {
    fireEvent.click(
      screen.getByRole("button", { name: "Example RSS 구독 해지" }),
    );
  });
  assert.ok(await screen.findByText("Example RSS 구독을 해지했어요"));
  assert.equal(
    methods.filter((request) => request.startsWith("DELETE ")).length,
    1,
  );
  assert.equal(screen.queryByRole("listitem"), null);
});

test("a full RSS swipe unsubscribes and Undo subscribes again without importing history", async () => {
  const methods = renderRss();
  swipe(await screen.findByRole("listitem"), 120);

  assert.ok(await screen.findByText("Example RSS 구독을 해지했어요"));
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "되돌리기" }));
  });
  assert.ok(await screen.findByRole("listitem"));
  assert.ok(methods.includes("POST /v1/rss-subscriptions"));
  const subscribe = vi
    .mocked(fetch)
    .mock.calls.find(
      ([path, init]) =>
        path === "/v1/rss-subscriptions" && init?.method === "POST",
    );
  assert.deepEqual(JSON.parse(String(subscribe?.[1]?.body)), {
    url: rssSource.url,
    importCount: 0,
  });
});

test("More offers the same RSS unsubscribe action", async () => {
  const methods = renderRss();
  await screen.findByRole("listitem");
  assert.equal(screen.queryByRole("button", { name: "구독 해지" }), null);
  fireEvent.click(screen.getByRole("button", { name: "더 보기: Example RSS" }));
  const unsubscribe = screen.getByRole("button", { name: "구독 해지" });
  assert.ok(unsubscribe.closest(".overflow-hidden") === null);
  await act(async () => {
    fireEvent.click(unsubscribe);
  });

  assert.ok(await screen.findByText("Example RSS 구독을 해지했어요"));
  assert.equal(
    methods.filter((request) => request.startsWith("DELETE ")).length,
    1,
  );
});

test("a failed RSS unsubscribe keeps its row and reports the failure", async () => {
  renderRss({ fail: true });
  await screen.findByRole("listitem");
  fireEvent.click(screen.getByRole("button", { name: "더 보기: Example RSS" }));
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "구독 해지" }));
  });

  assert.ok(await screen.findByRole("listitem"));
  assert.ok(await screen.findByRole("status"));
  assert.match(
    screen.getByRole("status").textContent ?? "",
    /구독을 해지하지 못했어요/,
  );
});

test("a pending RSS unsubscribe cannot be started twice", async () => {
  let finish!: () => void;
  const hold = new Promise<void>((resolve) => {
    finish = resolve;
  });
  const methods = renderRss({ hold });
  swipe(await screen.findByRole("listitem"), 60);
  const action = screen.getByRole("button", { name: "Example RSS 구독 해지" });
  fireEvent.click(action);
  fireEvent.click(action);
  finish();

  await screen.findByText("Example RSS 구독을 해지했어요");
  assert.equal(
    methods.filter((request) => request.startsWith("DELETE ")).length,
    1,
  );
});

test("a newsletter full swipe only reveals its tap-only publisher link", async () => {
  const methods = renderNewsletter();
  swipe(await screen.findByRole("listitem"), 120);

  const action = screen.getByRole("link", { name: "Example Letter 구독 해지" });
  assert.equal(
    action.getAttribute("href"),
    "https://publisher.example/unsubscribe",
  );
  assert.deepEqual(methods, ["GET /v1/subscriptions"]);
});

test("a newsletter with retry keeps retry visible and reveals unsubscribe only in More", async () => {
  renderNewsletter(["RETRY", "UNSUBSCRIBE"]);
  await screen.findByRole("listitem");

  assert.ok(screen.getByRole("button", { name: "다시 시도" }));
  assert.equal(screen.queryByRole("link", { name: "구독 해지" }), null);
  assert.equal(screen.queryByRole("button", { name: "구독 해지" }), null);

  fireEvent.click(
    screen.getByRole("button", { name: "더 보기: Example Letter" }),
  );
  assert.ok(screen.getByRole("button", { name: "다시 시도" }));
  const unsubscribe = screen.getByRole("link", {
    name: "Example Letter 구독 해지",
  });
  assert.equal(
    unsubscribe.getAttribute("href"),
    "https://publisher.example/unsubscribe",
  );
});

test("tapping the revealed newsletter action records its unsubscription", async () => {
  const methods = renderNewsletter();
  swipe(await screen.findByRole("listitem"), 60);
  await act(async () => {
    fireEvent.click(
      screen.getByRole("link", { name: "Example Letter 구독 해지" }),
    );
  });

  assert.ok(
    methods.includes("POST /v1/newsletter-subscriptions/letter-1/unsubscribed"),
  );
});
