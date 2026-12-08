import assert from "node:assert/strict";
import { afterEach, test, vi } from "vitest";
import { TOKEN_KEY } from "./get-guest-token";
import {
  getSubscriptions,
  markUnsubscribed,
  type NewsletterSubscription,
} from "./subscriptions";

const storage = {
  getItem: (key: string) => (key === TOKEN_KEY ? "account" : null),
  setItem: () => {},
};

const active: NewsletterSubscription = {
  kind: "NEWSLETTER",
  newsletterId: "weekly",
  name: "Weekly",
  state: "ACTIVE",
  lastError: null,
  latestLetterAt: "2026-12-01T09:00:00Z",
  unsubscribeUrl: "https://weekly.test/unsubscribe",
  actions: ["UNSUBSCRIBE"],
  signup: null,
};

afterEach(() => {
  vi.restoreAllMocks();
});

test("the subscription list is read from /v1/subscriptions", async () => {
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(Response.json({ subscriptions: [active] }))
    .mockResolvedValueOnce(new Response(null, { status: 500 }));

  assert.deepEqual(await getSubscriptions(storage), [active]);
  assert.equal(fetchMock.mock.calls[0][0], "/v1/subscriptions");
  await assert.rejects(getSubscriptions(storage), {
    message: "구독 목록을 불러오지 못했어요.",
  });
});

test("marking unsubscribed posts to the subscription and returns it updated", async () => {
  const unsubscribed = {
    ...active,
    state: "UNSUBSCRIBED",
    actions: ["RETRY"],
  } satisfies NewsletterSubscription;
  const fetchMock = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(Response.json(unsubscribed))
    .mockResolvedValueOnce(
      Response.json({ detail: "구독하지 않은 뉴스레터예요." }, { status: 404 }),
    );

  assert.deepEqual(await markUnsubscribed("weekly", storage), unsubscribed);
  const [path, init] = fetchMock.mock.calls[0];
  assert.equal(path, "/v1/newsletter-subscriptions/weekly/unsubscribed");
  assert.equal(init?.method, "POST");
  await assert.rejects(markUnsubscribed("weekly", storage), {
    message: "구독하지 않은 뉴스레터예요.",
  });
});
