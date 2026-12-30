import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { dirname, join, relative, resolve } from "node:path";
import { test } from "vitest";

const src = resolve(import.meta.dirname, "../..");
const decision = import.meta.dirname;
/** The Decision module's interface; everything else in it is private. */
const PUBLIC = ["use-feed", "use-library-decision", "switch-user"];

test("only the Decision module's interface is imported from outside it", () => {
  const leaks = readdirSync(src, { recursive: true, encoding: "utf8" })
    .filter((file) => /\.tsx?$/.test(file))
    .map((file) => join(src, file))
    .filter((file) => !file.startsWith(decision))
    .flatMap((file) =>
      [...readFileSync(file, "utf8").matchAll(/from\s+"([^"]+)"/g)]
        .map(([, specifier]) =>
          specifier.startsWith("@/")
            ? join(src, specifier.slice(2))
            : specifier.startsWith(".")
              ? resolve(dirname(file), specifier)
              : "",
        )
        .filter(
          (target) =>
            target.startsWith(`${decision}/`) &&
            !PUBLIC.includes(relative(decision, target)),
        )
        .map((target) => `${relative(src, file)} → ${relative(src, target)}`),
    );

  assert.deepEqual(leaks, []);
});
