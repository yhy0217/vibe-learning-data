import assert from "node:assert/strict";
import {
  existsSync,
  mkdirSync,
  mkdtempSync,
  readFileSync,
  realpathSync,
  symlinkSync,
} from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { PathRefused } from "./confine.ts";
import { write } from "./write.ts";

function setup() {
  const cwd = realpathSync(mkdtempSync(join(tmpdir(), "review-write-")));
  const artifacts = join(cwd, "artifacts");
  const out = join(artifacts, "dedup", "surviving_findings.json");
  const confinement = {
    cwd: join(cwd, "checkout"),
    roots: [],
    aliases: [
      { from: join(cwd, "checkout", ".stored_answers"), to: artifacts },
    ],
  };
  return { cwd, out, allow: { confinement, paths: [out] } };
}

test("Write creates an allowed output file, by the checkout alias or absolute", () => {
  const { cwd, out, allow } = setup();
  write(
    {
      file_path: ".stored_answers/dedup/surviving_findings.json",
      content: "{}",
    },
    allow,
  );
  assert.equal(readFileSync(out, "utf8"), "{}");
  assert.ok(!existsSync(join(cwd, "checkout")));
  write({ file_path: out, content: '{"findings":[]}' }, allow);
  assert.equal(readFileSync(out, "utf8"), '{"findings":[]}');
});

test("Write refuses any other path", () => {
  const { allow } = setup();
  for (const file_path of [
    ".stored_answers/dedup/other.json",
    "artifacts/dedup/surviving_findings.json",
    "../escape.json",
    "src/app.ts",
  ]) {
    assert.throws(
      () => write({ file_path, content: "{}" }, allow),
      PathRefused,
    );
  }
});

test("Write refuses content that is not JSON", () => {
  const { out, allow } = setup();
  assert.throws(
    () => write({ file_path: out, content: "```json\n{}\n```" }, allow),
    /not valid JSON/,
  );
});

test("Write refuses an output folder that is a symlink", () => {
  const { cwd, out, allow } = setup();
  const elsewhere = join(cwd, "elsewhere");
  mkdirSync(elsewhere);
  mkdirSync(join(cwd, "artifacts"));
  symlinkSync(elsewhere, join(cwd, "artifacts", "dedup"));
  assert.throws(
    () => write({ file_path: out, content: "{}" }, allow),
    /symlink/,
  );
});
