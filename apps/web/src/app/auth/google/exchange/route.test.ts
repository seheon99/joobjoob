import assert from "node:assert/strict";
import { afterEach, beforeEach, test, vi } from "vitest";
import { POST } from "./route";

const ORIGIN = "https://reader.example";
const VERIFIER = "a".repeat(64);

beforeEach(() => {
  vi.stubEnv("NEXT_PUBLIC_GOOGLE_CLIENT_ID", "test-client");
  vi.stubEnv("GOOGLE_CLIENT_SECRET", "test-secret");
});

afterEach(() => vi.unstubAllEnvs());

function exchange(site = "same-origin", verifier = VERIFIER) {
  return POST(
    new Request(`${ORIGIN}/auth/google/exchange`, {
      method: "POST",
      headers: { Origin: ORIGIN, "Sec-Fetch-Site": site },
      body: JSON.stringify({ code: "test-code", verifier }),
    }),
  );
}

test("exchanges the code with PKCE and returns only the ID token", async () => {
  const upstream = vi.spyOn(globalThis, "fetch").mockResolvedValue(
    Response.json({
      id_token: "test-id-token",
      access_token: "unused",
    }),
  );

  const response = await exchange();
  assert.equal(response.status, 200);
  assert.equal(response.headers.get("Cache-Control"), "no-store");
  assert.deepEqual(await response.json(), { idToken: "test-id-token" });
  const [url, init] = upstream.mock.calls[0];
  assert.equal(url, "https://oauth2.googleapis.com/token");
  assert.deepEqual(Object.fromEntries(init?.body as URLSearchParams), {
    grant_type: "authorization_code",
    client_id: "test-client",
    client_secret: "test-secret",
    redirect_uri: `${ORIGIN}/auth/google/callback`,
    code: "test-code",
    code_verifier: VERIFIER,
  });
});

test("rejects cross-site exchanges and invalid verifiers before contacting Google", async () => {
  const upstream = vi.spyOn(globalThis, "fetch");
  assert.equal((await exchange("cross-site")).status, 403);
  assert.equal((await exchange("same-origin", "invalid")).status, 400);
  assert.equal(upstream.mock.calls.length, 0);
});

test("discards the provider response body when Google rejects the code", async () => {
  vi.spyOn(globalThis, "fetch").mockResolvedValue(
    Response.json({ error_description: "provider details" }, { status: 400 }),
  );
  const response = await exchange();
  assert.equal(response.status, 401);
  assert.equal(await response.text(), "");
});
