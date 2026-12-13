import assert from "node:assert/strict";
import { test } from "vitest";
import { topicParticle } from "./topic-particle";

test("picks 은 after a final consonant and 는 otherwise", () => {
  assert.equal(topicParticle("조용한 아침 편지"), "는");
  assert.equal(topicParticle("데이터 읽는 법"), "은");
  assert.equal(topicParticle("Morning Brew"), "는");
});
