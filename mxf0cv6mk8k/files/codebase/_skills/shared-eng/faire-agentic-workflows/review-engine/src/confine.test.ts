import assert from "node:assert/strict";
import { realpathSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import { PathRefused, confine } from "./confine.ts";
import { makeLayout } from "./testing/layout.ts";

const layout = makeLayout();

test("a relative path inside the checkout resolves", () => {
  assert.equal(
    confine("src/app.ts", layout),
    realpathSync(join(layout.checkout, "src/app.ts")),
  );
});

test("a skill symlinked into the checkout from the trusted skills root is readable", () => {
  assert.equal(
    confine(".claude/skills/review-retries/SKILL.md", layout),
    realpathSync(join(layout.skills, "review-retries/SKILL.md")),
  );
});

test("the run's artifact folder is allowed", () => {
  assert.equal(
    confine(join(layout.artifacts, "pr.diff"), layout),
    realpathSync(join(layout.artifacts, "pr.diff")),
  );
});

const refused: [string, string][] = [
  ["a symlink to /etc", "etc-link/passwd"],
  ["/proc/self/environ", "/proc/self/environ"],
  ["an absolute path outside the roots", "/etc/passwd"],
  ["dot-dot out of the checkout", "../outside/secret.txt"],
  ["a file symlink out of the roots", "src/secret-link.ts"],
  [".git/config", ".git/config"],
  ["a symlink to .git/config", "git-config-link"],
  ["a missing file", "src/missing.ts"],
  ["a NUL byte", "src/app.ts\0.png"],
];

for (const [name, path] of refused) {
  test(`refuses ${name}`, () => {
    assert.throws(() => confine(path, layout), PathRefused);
  });
}

test("a root given through a symlink still matches", () => {
  const viaLink = {
    ...layout,
    roots: [join(layout.checkout, ".claude/skills/review-retries")],
  };
  assert.ok(confine(".claude/skills/review-retries/SKILL.md", viaLink));
});

test("an alias maps the prompt's artifact path onto the artifact folder outside the checkout", () => {
  const alias = join(layout.checkout, ".stored_answers/run");
  const c = { ...layout, aliases: [{ from: alias, to: layout.artifacts }] };
  assert.equal(
    confine(".stored_answers/run/pr.diff", c),
    realpathSync(join(layout.artifacts, "pr.diff")),
  );
  assert.throws(
    () => confine(".stored_answers/run/../../../outside/secret.txt", c),
    PathRefused,
  );
});
