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
import { afterEach, test, vi } from "vitest";
import { TOKEN_KEY } from "@/lib/api/stored-token";
import { EmailSignInForm } from "./email-sign-in-form";

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  window.localStorage.clear();
});

test("asks for the address, then for the code, and can resend after 60 seconds", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  window.localStorage.setItem(TOKEN_KEY, "guest");
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockImplementation(async (input) =>
      String(input) === "/v1/sessions/email"
        ? Response.json({ token: "account" })
        : new Response(null, { status: 204 }),
    );
  const onDone = vi.fn();
  render(createElement(EmailSignInForm, { purpose: "sign-in", onDone }));

  fireEvent.change(screen.getByLabelText("이메일"), {
    target: { value: "a@mail.test" },
  });
  fireEvent.click(screen.getByRole("button", { name: "로그인 링크 받기" }));
  const code = await screen.findByLabelText("6자리 코드");
  assert.equal(code.getAttribute("autocomplete"), "one-time-code");
  const resend = () =>
    screen.getByRole("button", { name: /다시 보내기/ }) as HTMLButtonElement;
  assert.equal(resend().disabled, true);
  for (let second = 0; second < 60; second++) {
    await act(() => vi.advanceTimersByTimeAsync(1000));
  }
  assert.equal(resend().disabled, false);

  fireEvent.change(code, { target: { value: "012345" } });
  fireEvent.click(screen.getByRole("button", { name: "로그인" }));
  await vi.waitFor(() => assert.equal(onDone.mock.calls.length, 1));

  assert.equal(window.localStorage.getItem(TOKEN_KEY), "account");
  assert.deepEqual(
    fetchMock.mock.calls.map(([url]) => url),
    ["/v1/sign-in-emails", "/v1/sessions/email"],
  );
});
