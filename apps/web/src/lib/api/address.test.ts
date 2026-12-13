import assert from "node:assert/strict";
import { test, vi } from "vitest";
import { getAddress } from "./get-address";
import { getAddressOptions } from "./get-address-options";
import { TOKEN_KEY } from "./get-guest-token";
import { issueAddress } from "./issue-address";
import { renameAddress } from "./rename-address";

const storage = {
  getItem: (key: string) => (key === TOKEN_KEY ? "account" : null),
  setItem: () => {},
  removeItem: () => {},
};

const issued = {
  handle: "alice-abc234",
  address: "alice-abc234@joobjoob.seheon.kr",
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

test("options are requested for the written front part", async () => {
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValue(
      Response.json({ backs: ["abc234", "zzzzzz"], displayName: "Alice" }),
    );

  const options = await getAddressOptions("alice", storage);

  assert.equal(fetchMock.mock.calls[0][0], "/v1/address/options?front=alice");
  assert.deepEqual(options, {
    backs: ["abc234", "zzzzzz"],
    displayName: "Alice",
  });
});

test("issuing sends the chosen parts and display name and explains a taken handle", async () => {
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(Response.json(issued, { status: 201 }))
    .mockResolvedValueOnce(new Response(null, { status: 409 }));

  assert.deepEqual(
    await issueAddress("alice", "abc234", "Alice", storage),
    issued,
  );
  const [url, init] = fetchMock.mock.calls[0];
  assert.equal(url, "/v1/address");
  assert.equal(init?.method, "POST");
  assert.equal(
    new Headers(init?.headers).get("Authorization"),
    "Bearer account",
  );
  assert.deepEqual(JSON.parse(String(init?.body)), {
    front: "alice",
    back: "abc234",
    displayName: "Alice",
  });

  await assert.rejects(issueAddress("alice", "abc234", "", storage), {
    message: "이미 쓰이는 주소예요. 다른 뒷부분을 골라 주세요.",
  });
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
