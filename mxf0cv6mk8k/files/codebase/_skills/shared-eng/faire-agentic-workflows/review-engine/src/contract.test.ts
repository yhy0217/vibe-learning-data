import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { validateFindingsFile } from "./findings.ts";

const FIXTURE = new URL(
  "../fixtures/findings/review-retries.json",
  import.meta.url,
);

test("the contract fixture that merge_findings.py is tested against is valid", () => {
  assert.deepEqual(
    validateFindingsFile(JSON.parse(readFileSync(FIXTURE, "utf8"))),
    [],
  );
});
