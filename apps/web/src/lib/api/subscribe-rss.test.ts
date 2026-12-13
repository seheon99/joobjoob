import assert from "node:assert/strict";
import { test, vi } from "vitest";
import { TOKEN_KEY } from "./get-guest-token";
import { getRssSubscriptions } from "./get-rss-subscriptions";
import { subscribeRss } from "./subscribe-rss";

const storage = {
  getItem: (key: string) => (key === TOKEN_KEY ? "stored" : null),
  setItem: () => {},
  removeItem: () => {},
};

test("subscribing posts the URL to /v1 with the guest token and returns the feed", async () => {
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValue(
      Response.json(
        { url: "https://example.com/rss", title: "Example" },
        { status: 201 },
      ),
    );

  assert.deepEqual(await subscribeRss("https://example.com/rss", storage, 0), {
    url: "https://example.com/rss",
    title: "Example",
  });
  const [url, init] = fetchMock.mock.calls[0];
  assert.equal(url, "/v1/rss-subscriptions");
  assert.equal(init?.method, "POST");
  assert.equal(
    new Headers(init?.headers).get("Authorization"),
    "Bearer stored",
  );
  assert.deepEqual(JSON.parse(String(init?.body)), {
    url: "https://example.com/rss",
    importCount: 0,
  });
});

test("a rejected subscription throws the server's reason", async () => {
  vi.spyOn(globalThis, "fetch").mockResolvedValue(
    Response.json(
      { detail: "올바른 RSS 또는 Atom 피드가 아닙니다." },
      { status: 502 },
    ),
  );

  await assert.rejects(subscribeRss("https://example.com/rss", storage, 0), {
    message: "올바른 RSS 또는 Atom 피드가 아닙니다.",
  });
});

test("the caller's RSS subscriptions are read from /v1/rss-subscriptions", async () => {
  const subscription = {
    id: "f1",
    url: "https://example.com/rss",
    title: "Example",
  };
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(Response.json({ subscriptions: [subscription] }))
    .mockResolvedValueOnce(new Response(null, { status: 500 }));

  assert.deepEqual(await getRssSubscriptions(storage), [subscription]);
  assert.equal(fetchMock.mock.calls[0][0], "/v1/rss-subscriptions");
  await assert.rejects(getRssSubscriptions(storage));
});
