import assert from "node:assert/strict";
import { test, vi } from "vitest";
import { TOKEN_KEY } from "./get-guest-token";
import { getMe } from "./get-me";
import { getSignInNonce } from "./get-sign-in-nonce";
import { logOut } from "./log-out";
import { signIn } from "./sign-in";
import { withdraw } from "./withdraw";

function memoryStorage(initial: Record<string, string> = {}) {
  const items = new Map(Object.entries(initial));
  return {
    getItem: (key: string) => items.get(key) ?? null,
    setItem: (key: string, value: string) => void items.set(key, value),
    removeItem: (key: string) => void items.delete(key),
  };
}

test("signing in sends the ID token with the guest token and keeps the new session token", async () => {
  const storage = memoryStorage({ [TOKEN_KEY]: "guest" });
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValue(Response.json({ token: "account" }));

  await signIn("google", "id-token", storage);

  const [url, init] = fetchMock.mock.calls[0];
  assert.equal(url, "/v1/sessions/google");
  assert.equal(init?.method, "POST");
  assert.equal(new Headers(init?.headers).get("Authorization"), "Bearer guest");
  assert.deepEqual(JSON.parse(String(init?.body)), { idToken: "id-token" });
  assert.equal(storage.getItem(TOKEN_KEY), "account");
});

test("a sign-in nonce is asked for as the current user", async () => {
  const storage = memoryStorage({ [TOKEN_KEY]: "guest" });
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValue(Response.json({ nonce: "n-1" }, { status: 201 }));

  assert.equal(await getSignInNonce(storage), "n-1");

  const [url, init] = fetchMock.mock.calls[0];
  assert.equal(url, "/v1/sign-in-nonces");
  assert.equal(init?.method, "POST");
  assert.equal(new Headers(init?.headers).get("Authorization"), "Bearer guest");
});

test("a refused sign-in nonce is an error", async () => {
  const storage = memoryStorage({ [TOKEN_KEY]: "guest" });
  vi.spyOn(globalThis, "fetch").mockResolvedValue(
    new Response(null, { status: 401 }),
  );

  await assert.rejects(getSignInNonce(storage));
});

test("a failed sign-in keeps the guest token", async () => {
  const storage = memoryStorage({ [TOKEN_KEY]: "guest" });
  vi.spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(new Response(null, { status: 401 }))
    // The session itself is fine; only the ID token was refused.
    .mockResolvedValueOnce(Response.json({ id: "u", linked: false }));

  await assert.rejects(signIn("apple", "bad", storage));
  assert.equal(storage.getItem(TOKEN_KEY), "guest");
});

test("logging out revokes the session and continues as a new guest", async () => {
  const storage = memoryStorage({ [TOKEN_KEY]: "account" });
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
    .mockResolvedValueOnce(Response.json({ token: "guest" }, { status: 201 }));

  await logOut(storage);

  const [url, init] = fetchMock.mock.calls[0];
  assert.equal(url, "/v1/logout");
  assert.equal(
    new Headers(init?.headers).get("Authorization"),
    "Bearer account",
  );
  assert.equal(fetchMock.mock.calls[1][0], "/v1/guest-tokens");
  assert.equal(storage.getItem(TOKEN_KEY), "guest");
});

test("withdrawing deletes the user on the server and continues as a new guest", async () => {
  const storage = memoryStorage({ [TOKEN_KEY]: "account" });
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
    .mockResolvedValueOnce(Response.json({ token: "guest" }, { status: 201 }));

  await withdraw(storage);

  const [url, init] = fetchMock.mock.calls[0];
  assert.equal(url, "/v1/me");
  assert.equal(init?.method, "DELETE");
  assert.equal(
    new Headers(init?.headers).get("Authorization"),
    "Bearer account",
  );
  assert.equal(fetchMock.mock.calls[1][0], "/v1/guest-tokens");
  assert.equal(storage.getItem(TOKEN_KEY), "guest");
});

test("a refused withdrawal keeps the token, so nothing looks deleted that isn't", async () => {
  const storage = memoryStorage({ [TOKEN_KEY]: "account" });
  vi.spyOn(globalThis, "fetch").mockResolvedValue(
    new Response(null, { status: 500 }),
  );

  await assert.rejects(withdraw(storage));
  assert.equal(storage.getItem(TOKEN_KEY), "account");
});

test("me names the provider and profile name an Account User signed in with", async () => {
  const fetchMock = vi.spyOn(globalThis, "fetch").mockResolvedValue(
    Response.json({
      id: "u1",
      linked: true,
      provider: "google",
      name: "Seheon",
    }),
  );

  const me = await getMe(memoryStorage({ [TOKEN_KEY]: "account" }));

  assert.equal(fetchMock.mock.calls[0][0], "/v1/me");
  assert.deepEqual(me, {
    id: "u1",
    linked: true,
    provider: "google",
    name: "Seheon",
  });
});

test("me preserves a 64-bit ID above JavaScript's safe integer range", async () => {
  vi.spyOn(globalThis, "fetch").mockResolvedValue(
    new Response(
      '{"id":9223372036854775000,"linked":false,"provider":null,"name":null}',
    ),
  );

  const me = await getMe(memoryStorage({ [TOKEN_KEY]: "guest" }));

  assert.equal(me.id, "9223372036854775000");
});
