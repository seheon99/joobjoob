import assert from "node:assert/strict";
import { test, vi } from "vitest";
import { getAddress } from "./get-address";
import { getAddressSuggestion } from "./get-address-suggestion";
import { TOKEN_KEY } from "./get-guest-token";
import { issueAddress } from "./issue-address";
import { renameAddress } from "./rename-address";

const storage = {
  getItem: (key: string) => (key === TOKEN_KEY ? "account" : null),
  setItem: () => {},
  removeItem: () => {},
};

const issued = {
  handle: "alice",
  address: "12+alice@users.joobjoob.seheon.kr",
  displayName: "Alice",
};

test("an issued address is returned, a missing one is null and a guest is told to link an account", async () => {
  vi.spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(Response.json(issued))
    .mockResolvedValueOnce(new Response(null, { status: 404 }))
    .mockResolvedValueOnce(new Response(null, { status: 403 }));

  assert.deepEqual(await getAddress(storage), {
    kind: "issued",
    address: issued,
  });
  assert.deepEqual(await getAddress(storage), { kind: "none" });
  assert.deepEqual(await getAddress(storage), { kind: "guest" });
});

test("issuing sends the chosen handle and returns the server-assigned address", async () => {
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(Response.json(issued, { status: 201 }));

  assert.deepEqual(await issueAddress("alice", "Alice", storage), issued);
  const [url, init] = fetchMock.mock.calls[0];
  assert.equal(url, "/v1/address");
  assert.equal(init?.method, "POST");
  assert.equal(
    new Headers(init?.headers).get("Authorization"),
    "Bearer account",
  );
  assert.deepEqual(JSON.parse(String(init?.body)), {
    handle: "alice",
    displayName: "Alice",
  });
});

test("address name suggestion uses the chosen handle", async () => {
  const fetchMock = vi.spyOn(globalThis, "fetch").mockResolvedValue(
    Response.json({
      displayName: "Alice",
      address: "12+alice@users.joobjoob.seheon.kr",
    }),
  );

  assert.deepEqual(await getAddressSuggestion("alice", storage), {
    displayName: "Alice",
    address: "12+alice@users.joobjoob.seheon.kr",
  });
  assert.equal(
    fetchMock.mock.calls[0][0],
    "/v1/address/suggestion?handle=alice",
  );
});

test("renaming sends the new display name, and clearing sends null", async () => {
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValue(Response.json({ ...issued, displayName: null }));

  const renamed = await renameAddress("  ", storage);

  const [url, init] = fetchMock.mock.calls[0];
  assert.equal(url, "/v1/address");
  assert.equal(init?.method, "PATCH");
  assert.deepEqual(JSON.parse(String(init?.body)), { displayName: null });
  assert.equal(renamed.displayName, null);
});
