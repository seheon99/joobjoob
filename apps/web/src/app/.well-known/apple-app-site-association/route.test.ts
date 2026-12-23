import assert from "node:assert/strict";
import { afterEach, test, vi } from "vitest";
import { GET } from "./route";

afterEach(() => {
  vi.unstubAllEnvs();
});

test("hands the iOS app the sign-in link and nothing else", async () => {
  vi.stubEnv("APPLE_APP_ID", "TEAMID1234.kr.seheon.joobjoob");

  const response = GET();

  assert.equal(response.headers.get("Content-Type"), "application/json");
  assert.deepEqual(await response.json(), {
    applinks: {
      details: [
        {
          appIDs: ["TEAMID1234.kr.seheon.joobjoob"],
          components: [{ "/": "/sign-in/email" }],
        },
      ],
    },
  });
});

test("claims no app until one is configured", () => {
  vi.stubEnv("APPLE_APP_ID", "");

  assert.equal(GET().status, 404);
});
