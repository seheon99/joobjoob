import assert from "node:assert/strict";
import { test, vi } from "vitest";
import { apiFetch } from "./api-fetch";
import { getGuestToken, TOKEN_KEY } from "./get-guest-token";
import { onSessionEnded } from "./on-session-ended";

function memoryStorage(initial: Record<string, string> = {}) {
  const items = new Map(Object.entries(initial));
  return {
    getItem: (key: string) => items.get(key) ?? null,
    setItem: (key: string, value: string) => void items.set(key, value),
    removeItem: (key: string) => void items.delete(key),
  };
}

test("first open obtains a guest token from the server once and stores it", async () => {
  const storage = memoryStorage();
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValue(Response.json({ token: "issued" }, { status: 201 }));

  const tokens = await Promise.all([
    getGuestToken(storage),
    getGuestToken(storage),
  ]);

  assert.deepEqual(tokens, ["issued", "issued"]);
  assert.equal(storage.getItem(TOKEN_KEY), "issued");
  assert.equal(fetchMock.mock.calls.length, 1);
  assert.deepEqual(fetchMock.mock.calls[0], [
    "/v1/guest-tokens",
    { method: "POST" },
  ]);
});

test("a stored token is reused without asking the server", async () => {
  const fetchMock = vi.spyOn(globalThis, "fetch");

  assert.equal(
    await getGuestToken(memoryStorage({ [TOKEN_KEY]: "stored" })),
    "stored",
  );
  assert.equal(fetchMock.mock.calls.length, 0);
});

test("a failed issue stores nothing", async () => {
  const storage = memoryStorage();
  vi.spyOn(globalThis, "fetch").mockResolvedValue(
    new Response(null, { status: 500 }),
  );

  await assert.rejects(getGuestToken(storage));
  assert.equal(storage.getItem(TOKEN_KEY), null);
});

test("v1 calls carry the token in the Authorization header, not the URL", async () => {
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValue(Response.json({}));

  await apiFetch("/v1/me", memoryStorage({ [TOKEN_KEY]: "stored" }));

  const [url, init] = fetchMock.mock.calls[0];
  assert.equal(url, "/v1/me");
  assert.equal(
    new Headers(init?.headers).get("Authorization"),
    "Bearer stored",
  );
});

test("with an API origin set, guest tokens and v1 calls go to that origin", async () => {
  vi.stubEnv("NEXT_PUBLIC_API_URL", "https://api.example");
  try {
    const fetchMock = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValueOnce(
        Response.json({ token: "issued" }, { status: 201 }),
      )
      .mockResolvedValueOnce(Response.json({}));

    await apiFetch("/v1/me", memoryStorage());

    assert.equal(
      fetchMock.mock.calls[0][0],
      "https://api.example/v1/guest-tokens",
    );
    assert.equal(fetchMock.mock.calls[1][0], "https://api.example/v1/me");
  } finally {
    vi.unstubAllEnvs();
  }
});

test("a session that ended elsewhere continues as a new guest and says so", async () => {
  const storage = memoryStorage({ [TOKEN_KEY]: "revoked" });
  const ended = vi.fn();
  const stop = onSessionEnded(ended);
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
    .mockResolvedValueOnce(Response.json({ token: "fresh" }, { status: 201 }))
    .mockResolvedValueOnce(Response.json({ articles: [] }));
  try {
    const response = await apiFetch("/v1/feed", storage);

    assert.equal(response.status, 200);
    assert.deepEqual(
      fetchMock.mock.calls.map(([url]) => url),
      ["/v1/feed", "/v1/me", "/v1/guest-tokens", "/v1/feed"],
    );
    assert.equal(
      new Headers(fetchMock.mock.calls[3][1]?.headers).get("Authorization"),
      "Bearer fresh",
    );
    assert.equal(storage.getItem(TOKEN_KEY), "fresh");
    assert.equal(ended.mock.calls.length, 1);
  } finally {
    stop();
  }
});

test("a 401 while the session is still valid is passed through", async () => {
  const storage = memoryStorage({ [TOKEN_KEY]: "live" });
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
    .mockResolvedValueOnce(Response.json({ id: "u", linked: false }));

  const response = await apiFetch("/v1/sessions/google", storage, {
    method: "POST",
  });

  assert.equal(response.status, 401);
  assert.equal(fetchMock.mock.calls.length, 2);
  assert.equal(storage.getItem(TOKEN_KEY), "live");
});

test("a write whose session ended is not resent as the new guest", async () => {
  const storage = memoryStorage({ [TOKEN_KEY]: "revoked" });
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
    .mockResolvedValueOnce(Response.json({ token: "fresh" }, { status: 201 }));

  const response = await apiFetch("/v1/rss-subscriptions", storage, {
    method: "POST",
    body: "{}",
  });

  assert.equal(response.status, 401);
  assert.deepEqual(
    fetchMock.mock.calls.map(([url]) => url),
    ["/v1/rss-subscriptions", "/v1/me", "/v1/guest-tokens"],
  );
  assert.equal(storage.getItem(TOKEN_KEY), "fresh");
});
