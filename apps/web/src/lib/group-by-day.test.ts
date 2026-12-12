import assert from "node:assert/strict";
import { test } from "vitest";
import type { LibraryArticle } from "@/lib/reader/types";
import { groupByDay } from "./group-by-day";

const at = (decidedAt: string) => ({ decidedAt }) as LibraryArticle;

test("groups articles by local day, labelling today, yesterday and older dates", () => {
  const now = new Date(2026, 11, 12, 9);
  const groups = groupByDay(
    [
      at(new Date(2026, 11, 12, 8).toISOString()),
      at(new Date(2026, 11, 12, 0, 5).toISOString()),
      at(new Date(2026, 11, 11, 23).toISOString()),
      at(new Date(2026, 11, 9, 12).toISOString()),
      at(new Date(2025, 0, 3, 12).toISOString()),
    ],
    now,
  );
  assert.deepEqual(
    groups.map((g) => [g.label, g.articles.length]),
    [
      ["오늘", 2],
      ["어제", 1],
      ["12월 9일 수요일", 1],
      ["2025년 1월 3일 금요일", 1],
    ],
  );
});
