// Parameters implemented, and only these, because they are the ones today's
// prompts in pr-ops/code-review-orchestrator.yaml name:
//   Read: file_path, offset, limit (grade_finding)
//   Grep: pattern, path
//   Glob: pattern, path
import assert from "node:assert/strict";
import { test } from "node:test";
import { PathRefused } from "./confine.ts";
import { makeLayout } from "./testing/layout.ts";
import { RipgrepMissing, SEARCH_MAX_LINES, glob, grep, read } from "./tools.ts";
import { writeFileSync } from "node:fs";
import { join } from "node:path";

const layout = makeLayout();

test("Read returns numbered lines", () => {
  assert.equal(
    read({ file_path: "src/app.ts" }, layout),
    "     1\texport const a = 1;\n     2\texport const retries = 3;\n     3\texport const b = 2;",
  );
});

test("Read honors offset and limit as 1-based lines", () => {
  assert.equal(
    read({ file_path: "src/app.ts", offset: 2, limit: 1 }, layout),
    "     2\texport const retries = 3;",
  );
});

test("Read past the end says so", () => {
  assert.match(
    read({ file_path: "src/app.ts", offset: 9 }, layout),
    /past the end of the file, which has 3 lines/,
  );
});

test("Read rejects a bad offset", () => {
  assert.throws(
    () => read({ file_path: "src/app.ts", offset: 0 }, layout),
    /offset must be a positive integer/,
  );
});

test("Read refuses a directory", () => {
  assert.throws(() => read({ file_path: "src" }, layout), /is a directory/);
});

test("Read follows a skill symlink into the trusted skills root", () => {
  assert.match(
    read({ file_path: ".claude/skills/review-retries/SKILL.md" }, layout),
    /Check retries/,
  );
});

test("Read refuses paths outside the roots", () => {
  for (const file_path of [
    "/proc/self/environ",
    "etc-link/passwd",
    ".git/config",
    "src/secret-link.ts",
  ]) {
    assert.throws(() => read({ file_path }, layout), PathRefused, file_path);
  }
});

test("Grep returns path:line:text and skips gitignored, .git and out-of-root files", async () => {
  const out = await grep({ pattern: "retries" }, layout);
  assert.deepEqual(out.split("\n").sort(), [
    "src/app.ts:2:export const retries = 3;",
    "src/nested/deep.ts:1:export const retries = 5;",
  ]);
});

test("Grep narrows to a path", async () => {
  assert.equal(
    await grep({ pattern: "retries", path: "src/nested" }, layout),
    "src/nested/deep.ts:1:export const retries = 5;",
  );
});

test("Grep searches the trusted skills root through its symlink", async () => {
  assert.match(
    await grep(
      { pattern: "Check", path: ".claude/skills/review-retries" },
      layout,
    ),
    /SKILL\.md:2:Check retries\./,
  );
});

test("Grep with no match says so", async () => {
  assert.equal(
    await grep({ pattern: "no-such-token" }, layout),
    "No matches found",
  );
});

test("Grep refuses a path outside the roots", async () => {
  await assert.rejects(
    grep({ pattern: "root", path: "/etc" }, layout),
    PathRefused,
  );
});

test("Grep reports a bad regex instead of returning nothing", async () => {
  await assert.rejects(grep({ pattern: "(" }, layout), /rg failed/);
});

test("Grep caps long output", async () => {
  writeFileSync(
    join(layout.checkout, "many.txt"),
    "hit\n".repeat(SEARCH_MAX_LINES + 5),
  );
  const out = await grep({ pattern: "hit", path: "many.txt" }, layout);
  const lines = out.split("\n");
  assert.equal(lines.length, SEARCH_MAX_LINES + 1);
  assert.equal(
    lines.at(-1),
    "(more lines not shown; narrow the pattern or path)",
  );
});

test("Grep stops reading once it has enough lines, however much rg would print", async () => {
  const big = makeLayout();
  writeFileSync(
    join(big.checkout, "huge.txt"),
    `hit ${"x".repeat(400)}\n`.repeat(170_000),
  );
  const out = await grep({ pattern: "hit", path: "huge.txt" }, big);
  assert.equal(out.split("\n").length, SEARCH_MAX_LINES + 1);
});

test("Grep ignores ignore files above the checkout and the PR's own .ignore and .rgignore", async () => {
  const l = makeLayout();
  writeFileSync(join(l.base, ".gitignore"), "*.ts\n");
  writeFileSync(join(l.checkout, ".ignore"), "src/nested/\n");
  writeFileSync(join(l.checkout, ".rgignore"), "src/app.ts\n");
  const out = await grep({ pattern: "retries" }, l);
  assert.deepEqual(out.split("\n").sort(), [
    "src/app.ts:2:export const retries = 3;",
    "src/nested/deep.ts:1:export const retries = 5;",
  ]);
});

test("Glob lists files under a path relative to that path, minus ignored ones", async () => {
  assert.equal(
    await glob({ pattern: "**/*.ts" }, layout),
    "src/app.ts\nsrc/nested/deep.ts",
  );
  assert.equal(
    await glob({ pattern: "nested/*.ts", path: "src" }, layout),
    "src/nested/deep.ts",
  );
});

test("Glob never returns gitignored files, even when the pattern names them", async () => {
  const l = makeLayout();
  assert.equal(await glob({ pattern: "*.txt" }, l), "No files found");
  assert.equal(await glob({ pattern: "build/*" }, l), "No files found");
  const all = (await glob({ pattern: "**" }, l)).split("\n");
  assert.ok(!all.includes("ignored.txt"), all.join(" "));
  assert.ok(!all.some((f) => f.startsWith("build/")), all.join(" "));
});

test("Glob matches a slash-free pattern at any depth, like a .gitignore pattern", async () => {
  assert.equal(
    await glob({ pattern: "deep.ts" }, layout),
    "src/nested/deep.ts",
  );
});

test("Glob never lists .git", async () => {
  const all = (await glob({ pattern: "**/*" }, layout)).split("\n");
  assert.ok(all.includes(".gitignore"), all.join(" "));
  assert.ok(!all.some((f) => f.split("/").includes(".git")), all.join(" "));
});

test("Glob with no match says so", async () => {
  assert.equal(await glob({ pattern: "*.rs" }, layout), "No files found");
});

test("Grep and Glob fail clearly when rg is missing", async () => {
  const path = process.env.PATH;
  process.env.PATH = "/nonexistent";
  try {
    await assert.rejects(grep({ pattern: "x" }, layout), RipgrepMissing);
    await assert.rejects(glob({ pattern: "*" }, layout), RipgrepMissing);
  } finally {
    process.env.PATH = path;
  }
});
