// @vitest-environment jsdom
import assert from "node:assert/strict";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { createElement } from "react";
import { afterEach, test, vi } from "vitest";
import { TOKEN_KEY } from "@/lib/api/stored-token";
import EmailLink from "./page";

/** Puts the fragment in the address bar as a fresh page load has it, without a `hashchange`. */
function openAt(hash: string) {
  window.history.replaceState(null, "", `/sign-in/email${hash}`);
}

afterEach(() => {
  cleanup();
  window.localStorage.clear();
  openAt("");
});

test("opening a link signs nobody in until the named address is confirmed", async () => {
  openAt("#token=abc");
  window.localStorage.setItem(TOKEN_KEY, "guest");
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockImplementation(async (input) =>
      String(input) === "/v1/sign-in-emails/preview"
        ? Response.json({ email: "a@mail.test", purpose: "SIGN_IN" })
        : Response.json({ token: "account" }),
    );
  render(createElement(EmailLink));

  await screen.findByText("a@mail.test");
  assert.equal(fetchMock.mock.calls.length, 1);
  fireEvent.click(screen.getByRole("button", { name: "로그인" }));

  await screen.findByText("로그인했어요.");
  assert.equal(window.localStorage.getItem(TOKEN_KEY), "account");
});

test("a linking mail adds the address instead of signing in", async () => {
  openAt("#token=abc");
  window.localStorage.setItem(TOKEN_KEY, "account");
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockImplementation(async (input) =>
      String(input) === "/v1/sign-in-emails/preview"
        ? Response.json({ email: "a@mail.test", purpose: "LINK" })
        : new Response(null, { status: 204 }),
    );
  render(createElement(EmailLink));

  fireEvent.click(await screen.findByRole("button", { name: "연결하기" }));

  await screen.findByText("이메일을 연결했어요.");
  assert.equal(fetchMock.mock.calls[1][0], "/v1/identities/email");
});

test("a dead link says so", async () => {
  openAt("#token=old");
  window.localStorage.setItem(TOKEN_KEY, "guest");
  vi.spyOn(globalThis, "fetch").mockResolvedValue(
    Response.json(
      { detail: "로그인 링크가 만료됐거나 이미 사용됐어요. 다시 받아 주세요." },
      { status: 410 },
    ),
  );
  render(createElement(EmailLink));

  await screen.findByText(
    "로그인 링크가 만료됐거나 이미 사용됐어요. 다시 받아 주세요.",
  );
  assert.equal(screen.queryByRole("button"), null);
});
