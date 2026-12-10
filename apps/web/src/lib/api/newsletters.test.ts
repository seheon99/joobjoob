import assert from "node:assert/strict";
import { afterEach, test, vi } from "vitest";
import { getCatalog } from "./get-catalog";
import { TOKEN_KEY } from "./get-guest-token";
import { subscribeNewsletter } from "./subscribe-newsletter";
import type { CatalogNewsletter } from "./types";

const storage = {
  getItem: (key: string) => (key === TOKEN_KEY ? "account" : null),
  setItem: () => {},
  removeItem: () => {},
};

const manual: CatalogNewsletter = {
  id: "weekly",
  name: "Weekly",
  description: "A weekly letter",
  signupUrl: "https://weekly.test/signup",
  state: "NEEDS_ACTION",
  lastError: null,
  signup: {
    url: "https://weekly.test/signup",
    address: "me-abcdef@joobjoob.seheon.kr",
    displayName: "Me",
  },
};

afterEach(() => {
  vi.restoreAllMocks();
});

test("the catalog is read from /v1/newsletters", async () => {
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(Response.json({ newsletters: [manual] }))
    .mockResolvedValueOnce(new Response(null, { status: 500 }));

  assert.deepEqual(await getCatalog(storage), [manual]);
  assert.equal(fetchMock.mock.calls[0][0], "/v1/newsletters");
  await assert.rejects(getCatalog(storage), {
    message: "뉴스레터 목록을 불러오지 못했어요.",
  });
});

test("subscribing posts the newsletter id and returns the manual signup details", async () => {
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(Response.json(manual));

  assert.deepEqual(await subscribeNewsletter("weekly", storage), manual);
  const [path, init] = fetchMock.mock.calls[0];
  assert.equal(path, "/v1/newsletter-subscriptions");
  assert.equal(init?.method, "POST");
  assert.deepEqual(JSON.parse(String(init?.body)), { newsletterId: "weekly" });
});

test("a refused subscription surfaces the server's reason", async () => {
  vi.spyOn(globalThis, "fetch").mockResolvedValueOnce(
    Response.json(
      { detail: "뉴스레터를 구독하려면 계정을 연결해 주세요." },
      { status: 403 },
    ),
  );

  await assert.rejects(subscribeNewsletter("weekly", storage), {
    message: "뉴스레터를 구독하려면 계정을 연결해 주세요.",
  });
});
