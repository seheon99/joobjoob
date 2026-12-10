// @vitest-environment jsdom
import assert from "node:assert/strict";
import { cleanup, render, waitFor } from "@testing-library/react";
import { createElement } from "react";
import { afterEach, test, vi } from "vitest";
import { TOKEN_KEY } from "@/lib/api/get-guest-token";
import LegalLayout from "./layout";
import Privacy from "./privacy/page";
import Terms from "./terms/page";

vi.mock("next/navigation", () => ({ usePathname: () => "/privacy" }));

afterEach(() => {
  cleanup();
  window.localStorage.clear();
});

/** Opens a legal page inside its layout, as a visitor arriving from a link would. */
function open(Page: () => React.ReactNode) {
  return render(createElement(LegalLayout, null, createElement(Page)))
    .container;
}

for (const [name, Page] of [
  ["privacy policy", Privacy],
  ["terms of service", Terms],
] as const) {
  test(`the ${name} names its operator, contact and effective date`, () => {
    const page = open(Page);
    assert.match(page.textContent ?? "", /유세헌/);
    assert.match(page.textContent ?? "", /시행일: 2026년 12월 10일/);
    assert.ok(page.querySelector('a[href="mailto:seheonyu99@gmail.com"]'));
  });

  test(`the ${name} links to both documents`, () => {
    const page = open(Page);
    assert.ok(page.querySelector('a[href="/privacy"]'));
    assert.ok(page.querySelector('a[href="/terms"]'));
  });

  test(`opening the ${name} calls no API, so no guest token is issued`, async () => {
    const fetch = vi.fn(() => Promise.reject(new Error("no network")));
    vi.stubGlobal("fetch", fetch);
    open(Page);
    // Give any effect or data hook a chance to run before checking nothing was asked of the API.
    await waitFor(() => new Promise((resolve) => setTimeout(resolve, 50)));
    vi.unstubAllGlobals();
    assert.equal(fetch.mock.calls.length, 0);
    assert.equal(window.localStorage.getItem(TOKEN_KEY), null);
  });
}
