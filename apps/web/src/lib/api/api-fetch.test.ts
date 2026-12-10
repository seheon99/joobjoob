import assert from "node:assert/strict";
import { test, vi } from "vitest";
import { apiFetch } from "./api-fetch";
import { getGuestToken, TOKEN_KEY } from "./get-guest-token";

function memoryStorage(initial: Record<string, string> = {}) {
  const items = new Map(Object.entries(initial));
  return {
    getItem: (key: string) => items.get(key) ?? null,
    setItem: (key: string, value: string) => void items.set(key, value),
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
