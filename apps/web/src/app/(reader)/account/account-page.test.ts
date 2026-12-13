// @vitest-environment jsdom
import assert from "node:assert/strict";
import { cleanup, render, screen } from "@testing-library/react";
import { createElement } from "react";
import { SWRConfig } from "swr";
import { afterEach, test, vi } from "vitest";
import { TOKEN_KEY } from "@/lib/api/stored-token";
import Account from "./page";

vi.mock("next/navigation", () => ({ usePathname: () => "/account" }));

afterEach(() => {
  vi.unstubAllGlobals();
  cleanup();
  window.localStorage.clear();
});

function renderAccount(responses: Record<string, () => Response>) {
  window.localStorage.setItem(TOKEN_KEY, "reader");
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) => {
      const respond = responses[new URL(url, "http://x").pathname];
      return respond ? respond() : new Response(null, { status: 404 });
    }),
  );
  return render(
    createElement(
      SWRConfig,
      { value: { provider: () => new Map() } },
      createElement(Account),
    ),
  ).container;
}

test("the account screen, where guests sign in, links to the terms and the privacy policy", () => {
  vi.stubGlobal(
    "fetch",
    vi.fn(() => new Promise(() => {})),
  );
  const page = render(createElement(Account)).container;
  assert.ok(page.querySelector('a[href="/terms"]'));
  assert.ok(page.querySelector('a[href="/privacy"]'));
});

test("a guest is told what signing in gives and can delete their data", async () => {
  renderAccount({
    "/v1/me": () =>
      Response.json({ id: "u", linked: false, provider: null, name: null }),
  });
  await screen.findByText("게스트로 쓰고 있어요");
  assert.ok(screen.getByRole("button", { name: "내 데이터 삭제" }));
  assert.equal(screen.queryByText("뉴스레터 받기"), null);
});

test("an Account User without an address sees who they are and is offered one", async () => {
  renderAccount({
    "/v1/me": () =>
      Response.json({
        id: "u",
        linked: true,
        provider: "google",
        name: "유세헌",
      }),
    "/v1/address": () => new Response(null, { status: 404 }),
  });
  await screen.findByText("아직 내 주소가 없어요");
  assert.ok(screen.getByText("유세헌"));
  assert.ok(screen.getByText("Google 계정으로 로그인함"));
  assert.ok(screen.getByRole("button", { name: "내 주소 만들기" }));
  assert.ok(screen.getByRole("button", { name: "로그아웃" }));
  assert.ok(screen.getByRole("button", { name: "계정 삭제" }));
});

test("an Account User with an address sees it with the name letters are sent under", async () => {
  renderAccount({
    "/v1/me": () =>
      Response.json({ id: "u", linked: true, provider: "apple", name: null }),
    "/v1/address": () =>
      Response.json({
        handle: "seheon-k7p2",
        address: "seheon-k7p2@joobjoob.seheon.kr",
        displayName: "세헌",
      }),
  });
  await screen.findByText("seheon-k7p2@joobjoob.seheon.kr");
  assert.ok(screen.getByText("세헌"));
  assert.ok(screen.getByText("Apple 계정으로 로그인함"));
  assert.ok(screen.getByRole("button", { name: "복사" }));
  assert.ok(screen.getByRole("button", { name: "바꾸기" }));
});
