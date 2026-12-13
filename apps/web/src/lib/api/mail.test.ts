import assert from "node:assert/strict";
import { test, vi } from "vitest";
import { TOKEN_KEY } from "./get-guest-token";
import { getMail, mailFrame, readMail } from "./mail";

const storage = {
  getItem: (key: string) => (key === TOKEN_KEY ? "account" : null),
  setItem: () => {},
  removeItem: () => {},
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

test("a mail is read from /v1/mail/{id} with its bodies", async () => {
  const mail = {
    id: "m1",
    from: "news@weekly.test",
    subject: "Please confirm",
    receivedAt: "2026-12-08T09:41:45Z",
    html: '<a href="https://weekly.test/confirm">Confirm</a>',
    text: "Confirm at https://weekly.test/confirm",
  };
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(Response.json(mail))
    .mockResolvedValueOnce(new Response(null, { status: 404 }));

  assert.deepEqual(await readMail("m1", storage), mail);
  assert.equal(fetchMock.mock.calls[0][0], "/v1/mail/m1");
  await assert.rejects(readMail("m2", storage), {
    message: "메일을 열지 못했어요.",
  });
});

test("mail HTML is framed so its links open in a new tab without a referrer", () => {
  const framed = mailFrame('<a href="https://weekly.test/confirm">Confirm</a>');

  assert.match(framed, /^<base target="_blank">/);
  assert.match(framed, /<meta name="referrer" content="no-referrer">/);
  assert.match(
    framed,
    /<a href="https:\/\/weekly.test\/confirm">Confirm<\/a>$/,
  );
});
