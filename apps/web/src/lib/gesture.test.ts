import assert from "node:assert/strict";
import { test } from "vitest";
import { gestureAction } from "./gesture.ts";

test("decisions require 80 pixels on the dominant horizontal axis", () => {
  assert.equal(gestureAction(79, 0), null);
  assert.equal(gestureAction(-80, 10), "discard");
  assert.equal(gestureAction(80, 10), "pick");
  assert.equal(gestureAction(20, -80), null);
  assert.equal(gestureAction(90, 100), null);
  assert.equal(gestureAction(0, 100), null);
});
