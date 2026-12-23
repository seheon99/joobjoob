import assert from "node:assert/strict";
import { test, vi } from "vitest";
import { addEmailIdentity } from "./add-email-identity";
import { TOKEN_KEY } from "./get-guest-token";
import { requestSignInEmail } from "./request-sign-in-email";
import { signInWithEmail } from "./sign-in-with-email";

function memoryStorage(initial: Record<string, string> = {}) {
  const items = new Map(Object.entries(initial));
  return {
    getItem: (key: string) => items.get(key) ?? null,
    setItem: (key: string, value: string) => void items.set(key, value),
    removeItem: (key: string) => void items.delete(key),
  };
}

test("signing in with a code keeps the new session token", async () => {
  const storage = memoryStorage({ [TOKEN_KEY]: "guest" });
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValue(Response.json({ token: "account" }));

  await signInWithEmail({ email: "a@mail.test", code: "012345" }, storage);

  const [url, init] = fetchMock.mock.calls[0];
  assert.equal(url, "/v1/sessions/email");
  assert.equal(new Headers(init?.headers).get("Authorization"), "Bearer guest");
  assert.deepEqual(JSON.parse(String(init?.body)), {
    email: "a@mail.test",
    code: "012345",
  });
  assert.equal(storage.getItem(TOKEN_KEY), "account");
});

test("a refused mail says why, and a refused link keeps the token", async () => {
  const storage = memoryStorage({ [TOKEN_KEY]: "guest" });
  vi.spyOn(globalThis, "fetch").mockImplementation(async () =>
    Response.json({ detail: "이메일 주소를 확인해 주세요." }, { status: 400 }),
  );

  await assert.rejects(requestSignInEmail("x", storage), {
    message: "이메일 주소를 확인해 주세요.",
  });
  await assert.rejects(signInWithEmail({ linkToken: "old" }, storage));
  await assert.rejects(addEmailIdentity({ linkToken: "old" }, storage));
  assert.equal(storage.getItem(TOKEN_KEY), "guest");
});
