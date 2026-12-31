// @vitest-environment jsdom
import assert from "node:assert/strict";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { createElement } from "react";
import { test, vi } from "vitest";
import { LibraryArticleRow } from "./library-article-row";

const article = {
  id: "a",
  title: "First article",
  summary: "Summary",
  url: "https://example.com/a",
  imageUrl: null,
  publishedAt: null,
  ad: false,
  source: { kind: "rss", title: "Example" },
  decidedAt: "2026-12-09T00:00:00Z",
};

function setup() {
  cleanup();
  const onDiscard = vi.fn();
  render(createElement(LibraryArticleRow, { article, onDiscard }));
  const row = screen.getByRole("listitem");
  const move = (x: number, y = 100) =>
    fireEvent.pointerMove(row, {
      pointerId: 1,
      pointerType: "touch",
      clientX: x,
      clientY: y,
    });
  const up = (x: number, y = 100) =>
    fireEvent.pointerUp(row, {
      pointerId: 1,
      pointerType: "touch",
      clientX: x,
      clientY: y,
    });
  const down = (x: number, y = 100) =>
    fireEvent.pointerDown(row, {
      pointerId: 1,
      pointerType: "touch",
      clientX: x,
      clientY: y,
    });
  return { row, onDiscard, down, move, up };
}

test("a short right swipe reveals a labeled action without discarding", () => {
  const { down, move, up, onDiscard } = setup();
  down(120);
  move(180);
  up(180);

  assert.equal(onDiscard.mock.calls.length, 0);
  assert.ok(screen.getByRole("button", { name: "버리기: First article" }));
  assert.ok(screen.getByRole("button", { name: "더 보기: First article" }));
});

test("a regular row tap is allowed, but a swipe suppresses its follow-up click", () => {
  const { down, move, up, onDiscard } = setup();
  const original = screen.getByRole("link", { name: /First article/ });

  const tap = new MouseEvent("click", { bubbles: true, cancelable: true });
  original.dispatchEvent(tap);
  assert.equal(tap.defaultPrevented, false);

  down(120);
  move(190);
  up(190);
  const swipeClick = new MouseEvent("click", {
    bubbles: true,
    cancelable: true,
  });
  original.dispatchEvent(swipeClick);

  assert.equal(swipeClick.defaultPrevented, true);
  assert.equal(onDiscard.mock.calls.length, 0);
});

test("a full right swipe discards and a More menu offers the same action", () => {
  const { down, move, up, onDiscard } = setup();
  down(120);
  move(240);
  up(240);
  assert.equal(onDiscard.mock.calls.length, 1);

  fireEvent.click(
    screen.getByRole("button", { name: "더 보기: First article" }),
  );
  fireEvent.click(screen.getByRole("button", { name: "버리기" }));
  assert.equal(onDiscard.mock.calls.length, 2);
});

test("the More discard action is outside the clipped swipe row", () => {
  const { onDiscard } = setup();
  fireEvent.click(
    screen.getByRole("button", { name: "더 보기: First article" }),
  );

  const discard = screen.getByRole("button", { name: "버리기" });
  assert.ok(discard.closest(".overflow-hidden") === null);
  fireEvent.click(discard);
  assert.equal(onDiscard.mock.calls.length, 1);
});

test("vertical movement and both browser edge gestures cannot discard", () => {
  const { down, move, up, onDiscard, row } = setup();
  down(120);
  move(126, 180);
  up(126, 180);
  assert.equal(onDiscard.mock.calls.length, 0);
  assert.equal(
    row.querySelector("div[style]")?.getAttribute("style"),
    "transform: translateX(0px);",
  );

  down(10);
  move(160);
  up(160);
  down(window.innerWidth - 10);
  move(window.innerWidth - 160);
  up(window.innerWidth - 160);
  assert.equal(onDiscard.mock.calls.length, 0);
});
