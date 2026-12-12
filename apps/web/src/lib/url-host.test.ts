import assert from "node:assert/strict";
import { test } from "vitest";
import { urlHost } from "./url-host";

test("shows a URL's host, or the input when it isn't a URL", () => {
  assert.equal(urlHost("https://eng.example.com/rss?x=1"), "eng.example.com");
  assert.equal(urlHost("not a url"), "not a url");
});
