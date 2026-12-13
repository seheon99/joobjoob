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
import Catalog from "./catalog/page";

vi.mock("next/navigation", () => ({ usePathname: () => "/subscriptions" }));

afterEach(() => {
  vi.unstubAllGlobals();
  cleanup();
  window.localStorage.clear();
});

test("readers choose how much recommended RSS history to import and can unsubscribe and re-subscribe", async () => {
  window.localStorage.setItem(TOKEN_KEY, "reader");
  const source = {
    id: "rss-1",
    title: "Example RSS",
    url: "https://example.org/feed",
  };
  let subscribed = false;
  let availableArticleCount = 2;
  const requests: unknown[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      if (path === "/v1/rss-catalog") return Response.json({ feeds: [source] });
      if (path === "/v1/newsletters") return Response.json({ newsletters: [] });
      if (path === "/v1/rss-subscriptions/preview") {
        return Response.json({
          ...source,
          availableArticleCount: subscribed ? 0 : availableArticleCount,
          subscribed,
        });
      }
      if (path === "/v1/rss-subscriptions" && init?.method === "POST") {
        const request = JSON.parse(String(init.body));
        requests.push(request);
        if (request.importCount > availableArticleCount) {
          return Response.json(
            { detail: "가져올 소식을 다시 선택해 주세요." },
            { status: 409 },
          );
        }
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
      createElement(Catalog),
    ),
  );

  fireEvent.click(
    await screen.findByRole("button", { name: "Example RSS 구독 설정" }),
  );
  const articleCountSlider = await screen.findByRole("slider", {
    name: "가져올 이전 소식",
  });
  assert.equal((articleCountSlider as HTMLInputElement).value, "0");
  assert.ok(screen.getByRole("button", { name: "구독하기" }));
  assert.deepEqual(requests, []);

  fireEvent.change(articleCountSlider, { target: { value: "2" } });
  availableArticleCount = 1;
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "2개 받고 구독하기" }));
  });
  await screen.findByText("가져올 소식을 다시 선택해 주세요.");
  assert.equal((articleCountSlider as HTMLInputElement).value, "0");
  assert.equal((articleCountSlider as HTMLInputElement).max, "1");

  fireEvent.change(articleCountSlider, { target: { value: "1" } });
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "1개 받고 구독하기" }));
  });
  await screen.findByText("1개의 소식이 추가되었어요!");
  await act(async () => {
    fireEvent.click(await screen.findByRole("button", { name: "돌아가기" }));
  });
  await act(async () => {
    fireEvent.click(
      await screen.findByRole("button", { name: "Example RSS 구독 해지" }),
    );
  });
  fireEvent.click(
    await screen.findByRole("button", { name: "Example RSS 구독 설정" }),
  );
  // The sheet from the first subscription finishes closing before this one opens.
  const subscribe = await screen.findByRole(
    "button",
    { name: "구독하기" },
    { timeout: 3000 },
  );
  await act(async () => {
    fireEvent.click(subscribe);
  });
  await screen.findByText("구독을 시작했어요!");
  await act(async () => {
    fireEvent.click(await screen.findByRole("button", { name: "돌아가기" }));
  });
  await screen.findByRole("button", { name: "Example RSS 구독 해지" });

  assert.deepEqual(requests, [
    { url: source.url, importCount: 2 },
    { url: source.url, importCount: 1 },
    { url: source.url, importCount: 0 },
  ]);
});
