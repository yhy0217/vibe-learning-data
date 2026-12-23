import {
  mkdirSync,
  mkdtempSync,
  rmSync,
  symlinkSync,
  writeFileSync,
} from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import type { Confinement } from "../confine.ts";

export type Layout = Confinement & {
  base: string;
  checkout: string;
  skills: string;
  artifacts: string;
  outside: string;
};

function write(path: string, text: string): void {
  mkdirSync(dirname(path), { recursive: true });
  writeFileSync(path, text);
}

const created: string[] = [];
process.once("exit", () => {
  for (const dir of created) rmSync(dir, { recursive: true, force: true });
});

export function tempDir(): string {
  const dir = mkdtempSync(join(tmpdir(), "review-engine-"));
  created.push(dir);
  return dir;
}

export function makeLayout(): Layout {
  const base = tempDir();
  const checkout = join(base, "checkout");
  const skills = join(base, "shared-eng", "skills");
  const artifacts = join(base, "artifacts");
  const outside = join(base, "outside");

  write(
    join(checkout, "src", "app.ts"),
    "export const a = 1;\nexport const retries = 3;\nexport const b = 2;\n",
  );
  write(
    join(checkout, "src", "nested", "deep.ts"),
    "export const retries = 5;\n",
  );
  write(join(checkout, ".gitignore"), "ignored.txt\nbuild/\n");
  write(join(checkout, "ignored.txt"), "retries hidden by gitignore\n");
  write(join(checkout, "build", "out.ts"), "export const retries = 9;\n");
  write(
    join(checkout, ".git", "config"),
    "[remote]\n\turl = https://x-access-token:retries@github.com/o/r\n",
  );
  write(
    join(skills, "review-retries", "SKILL.md"),
    "# Retries\nCheck retries.\n",
  );
  write(join(artifacts, "pr.diff"), "+export const retries = 3;\n");
  write(join(outside, "secret.txt"), "retries outside the roots\n");

  mkdirSync(join(checkout, ".claude", "skills"), { recursive: true });
  symlinkSync(
    join(skills, "review-retries"),
    join(checkout, ".claude", "skills", "review-retries"),
  );
  symlinkSync("/etc", join(checkout, "etc-link"));
  symlinkSync(
    join(outside, "secret.txt"),
    join(checkout, "src", "secret-link.ts"),
  );
  symlinkSync(
    join(checkout, ".git", "config"),
    join(checkout, "git-config-link"),
  );

  return {
    base,
    checkout,
    skills,
    artifacts,
    outside,
    cwd: checkout,
    roots: [checkout, skills, artifacts],
  };
}
