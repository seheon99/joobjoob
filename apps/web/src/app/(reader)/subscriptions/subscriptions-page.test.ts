// @vitest-environment jsdom
import assert from "node:assert/strict";
import { cleanup, render } from "@testing-library/react";
import { createElement } from "react";
import { afterEach, test, vi } from "vitest";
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
