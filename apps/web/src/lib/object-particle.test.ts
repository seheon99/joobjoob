import assert from "node:assert/strict";
import { test } from "vitest";
import { objectParticle } from "./object-particle";

test("picks 을 after a final consonant and 를 otherwise", () => {
  assert.equal(objectParticle("엘리스 모먼트"), "를");
  assert.equal(objectParticle("조용한 아침 편지"), "를");
  assert.equal(objectParticle("데이터 읽는 법"), "을");
  assert.equal(objectParticle("Morning Brew"), "를");
});
