// @vitest-environment jsdom
import assert from "node:assert/strict";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { createElement } from "react";
import { SWRConfig } from "swr";
import { afterEach, test, vi } from "vitest";
import { TOKEN_KEY } from "@/lib/api/stored-token";
import Home from "./page";

afterEach(() => {
  cleanup();
  window.localStorage.clear();
});

test("the triage tab shows completion when an RSS subscriber has no pending articles", async () => {
  window.localStorage.setItem(TOKEN_KEY, "reader");
  vi.spyOn(globalThis, "fetch").mockImplementation(async (input) => {
    switch (String(input)) {
      case "/v1/feed":
        return Response.json({ articles: [] });
      case "/v1/rss-subscriptions":
        return Response.json({
          subscriptions: [
            { id: "rss-1", title: "Example", url: "https://example.org/feed" },
          ],
        });
      default:
        throw new Error(`Unexpected request: ${input}`);
    }
  });

  render(
    createElement(
      SWRConfig,
      { value: { provider: () => new Map() } },
      createElement(Home),
    ),
  );

  await screen.findByText("모든 소식을 살펴봤어요.");
  assert.equal(
    screen.queryByText("구독 설정에서 첫 피드를 등록해 주세요."),
    null,
  );
});

test("the next article waits behind the current one and takes its place in the same element", async () => {
  window.localStorage.setItem(TOKEN_KEY, "reader");
  const articles = ["first", "second", "third"].map((id) => ({
    id,
    title: id,
    summary: "",
    url: `https://example.org/${id}`,
    imageUrl: null,
    publishedAt: null,
    ad: false,
    source: { kind: "rss", title: "Example" },
  }));
  vi.spyOn(globalThis, "fetch").mockImplementation(async (input) => {
    switch (String(input)) {
      case "/v1/feed":
        return Response.json({ articles });
      case "/v1/rss-subscriptions":
        return Response.json({ subscriptions: [] });
      default:
        return new Response(null, { status: 204 });
    }
  });

  render(
    createElement(
      SWRConfig,
      { value: { provider: () => new Map() } },
      createElement(Home),
    ),
  );

  const card = (title: string) => screen.getByText(title).closest("article");
  await screen.findByText("first");
  const next = card("second");
  assert.equal(card("first")?.hasAttribute("inert"), false);
  assert.equal(next?.hasAttribute("inert"), true);
  assert.equal(screen.queryByText("third"), null);

  fireEvent.click(screen.getByLabelText("챙기기"));

  assert.equal(screen.queryByText("first"), null);
  assert.equal(card("second"), next);
  assert.equal(next?.hasAttribute("inert"), false);
  assert.equal(card("third")?.hasAttribute("inert"), true);
});
