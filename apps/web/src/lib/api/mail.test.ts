import assert from "node:assert/strict";
import { test, vi } from "vitest";
import { TOKEN_KEY } from "./get-guest-token";
import { getMail } from "./mail";

const storage = {
  getItem: (key: string) => (key === TOKEN_KEY ? "account" : null),
  setItem: () => {},
};

test("the mail list is read from /v1/mail", async () => {
  const mail = {
    id: "m1",
    from: "news@weekly.test",
    subject: "Weekly #1",
    receivedAt: "2026-12-08T09:41:45Z",
  };
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(Response.json({ mails: [mail] }))
    .mockResolvedValueOnce(new Response(null, { status: 500 }));

  assert.deepEqual(await getMail(storage), [mail]);
  assert.equal(fetchMock.mock.calls[0][0], "/v1/mail");
  await assert.rejects(getMail(storage), {
    message: "메일을 불러오지 못했어요.",
  });
});
