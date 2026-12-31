// @vitest-environment jsdom
import assert from "node:assert/strict";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { createElement } from "react";
import { afterEach, test, vi } from "vitest";
import { TOKEN_KEY } from "@/lib/api/stored-token";
import { AddressFlow } from "./address-flow";

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  window.localStorage.clear();
  vi.restoreAllMocks();
});

test("shows the current server address under the handle and confirms and issues that choice", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  window.localStorage.setItem(TOKEN_KEY, "account");
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockImplementation(async (input) => {
      const url = String(input);
      if (url.startsWith("/v1/address/suggestion")) {
        const handle = new URL(url, "http://localhost").searchParams.get(
          "handle",
        );
        return Response.json({
          displayName: "Seheon",
          address: `12+${handle}@users.joobjoob.seheon.kr`,
        });
      }
      if (url === "/v1/address") {
        return Response.json(
          {
            handle: "newname",
            address: "12+newname@users.joobjoob.seheon.kr",
            displayName: "Seheon",
          },
          { status: 201 },
        );
      }
      throw new Error(`Unexpected request: ${url}`);
    });
  const onIssued = vi.fn();
  render(
    createElement(AddressFlow, { open: true, onClose: vi.fn(), onIssued }),
  );
  fireEvent.change(screen.getByLabelText("주소 이름"), {
    target: { value: "newname" },
  });
  await act(() => vi.advanceTimersByTimeAsync(300));
  const preview = await screen.findByText(
    "12+newname@users.joobjoob.seheon.kr",
  );
  assert.equal(preview.tagName, "P");
  assert.equal(screen.queryByText(/번호/), null);
  fireEvent.click(screen.getByRole("button", { name: "주소 만들기" }));
  assert.ok(
    within(screen.getByRole("alertdialog")).getByText(
      "12+newname@users.joobjoob.seheon.kr",
    ),
  );
  fireEvent.click(
    within(screen.getByRole("alertdialog")).getByRole("button", {
      name: "주소 만들기",
    }),
  );
  await vi.waitFor(() => assert.equal(onIssued.mock.calls.length, 1));
  assert.equal(
    screen.getByText("내 주소").parentElement?.querySelector("span.text-u-body")
      ?.textContent,
    "12+newname@users.joobjoob.seheon.kr",
  );
  assert.deepEqual(
    fetchMock.mock.calls.map(([url]) => String(url)),
    ["/v1/address/suggestion?handle=newname", "/v1/address"],
  );
});

test("a late suggestion for an earlier handle cannot replace the current address", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  window.localStorage.setItem(TOKEN_KEY, "account");
  let resolveOld!: (value: Response) => void;
  vi.spyOn(globalThis, "fetch").mockImplementation((input) => {
    const url = String(input);
    if (url.includes("handle=oldname"))
      return new Promise((resolve) => {
        resolveOld = resolve;
      });
    return Promise.resolve(
      Response.json({
        displayName: "Name",
        address: "12+newname@users.joobjoob.seheon.kr",
      }),
    );
  });
  render(createElement(AddressFlow, { open: true, onClose: vi.fn() }));
  const handle = screen.getByLabelText("주소 이름");
  fireEvent.change(handle, { target: { value: "oldname" } });
  await act(() => vi.advanceTimersByTimeAsync(300));
  fireEvent.change(handle, { target: { value: "newname" } });
  await act(() => vi.advanceTimersByTimeAsync(300));
  await screen.findByText("12+newname@users.joobjoob.seheon.kr");
  await act(async () =>
    resolveOld(
      Response.json({
        displayName: "Name",
        address: "12+oldname@users.joobjoob.seheon.kr",
      }),
    ),
  );
  assert.ok(screen.getByText("12+newname@users.joobjoob.seheon.kr"));
  assert.equal(screen.queryByText("12+oldname@users.joobjoob.seheon.kr"), null);
});

test("continues newsletter signup after issuing the confirmed address", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  window.localStorage.setItem(TOKEN_KEY, "account");
  const subscribed = {
    id: "weekly",
    name: "Weekly",
    description: "",
    signupUrl: "https://example.test/signup",
    state: "REQUESTED" as const,
    lastError: null,
    signup: null,
  };
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockImplementation(async (input) => {
      const url = String(input);
      if (url.startsWith("/v1/address/suggestion")) {
        return Response.json({
          displayName: "Name",
          address: "12+alice@users.joobjoob.seheon.kr",
        });
      }
      if (url === "/v1/address") {
        return Response.json(
          {
            handle: "alice",
            address: "12+alice@users.joobjoob.seheon.kr",
            displayName: "Name",
          },
          { status: 201 },
        );
      }
      if (url === "/v1/newsletter-subscriptions") {
        return Response.json(subscribed, { status: 201 });
      }
      throw new Error(`Unexpected request: ${url}`);
    });
  const onSubscribed = vi.fn();
  render(
    createElement(AddressFlow, {
      open: true,
      newsletter: subscribed,
      onClose: vi.fn(),
      onSubscribed,
    }),
  );
  fireEvent.change(screen.getByLabelText("주소 이름"), {
    target: { value: "alice" },
  });
  await act(() => vi.advanceTimersByTimeAsync(300));
  await screen.findByText("12+alice@users.joobjoob.seheon.kr");
  fireEvent.click(screen.getByRole("button", { name: "주소 만들고 구독하기" }));
  fireEvent.click(
    within(screen.getByRole("alertdialog")).getByRole("button", {
      name: "주소 만들고 구독하기",
    }),
  );
  await vi.waitFor(() => assert.equal(onSubscribed.mock.calls.length, 1));
  assert.deepEqual(
    fetchMock.mock.calls.map(([url]) => String(url)),
    [
      "/v1/address/suggestion?handle=alice",
      "/v1/address",
      "/v1/newsletter-subscriptions",
    ],
  );
});
