import { execFileSync } from "node:child_process";
import { mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

import { describe, expect, it } from "vitest";

import { BACKEND } from "../../lib/config.ts";
import { cadenceChangesSince } from "../../lib/inventory.ts";

describe("cadenceChangesSince", () => {
  const root = mkdtempSync(join(tmpdir(), "cadence-"));
  const dir = BACKEND.cadenceScanDirs[0];
  const git = (...args: string[]) =>
    execFileSync(
      "git",
      [
        "-C",
        root,
        "-c",
        "user.name=t",
        "-c",
        "user.email=t@t",
        "-c",
        "commit.gpgsign=false",
        ...args,
      ],
      { encoding: "utf8" },
    ).trim();
  const write = (path: string, text: string) => {
    mkdirSync(join(root, path, ".."), { recursive: true });
    writeFileSync(join(root, path), text);
  };

  git("init", "-q");
  write(`${dir}/FairePayRecoveryTask.kt`, "every 7 days");
  write(`${dir}/FairePayRecoveryJobHandler.kt`, "day 3");
  git("add", ".");
  git("commit", "-q", "-m", "baseline");
  const baseline = git("rev-parse", "--short=12", "HEAD");
  write(`${dir}/FairePayRecoveryTask.kt`, "every 14 days");
  write(`${dir}/FairePayRecoveryEmailCompiler.kt`, "not a cadence file");
  write("unrelated/SomethingTask.kt", "outside the scan dirs");
  git("add", ".");
  git("commit", "-q", "-m", "change");

  it("lists the cadence files changed since the baseline, as cited", () => {
    expect(cadenceChangesSince(root, baseline)).toEqual({
      since: baseline,
      paths: [`backend/${dir}/FairePayRecoveryTask.kt`],
    });
  });

  it("is off when there is no previous run", () => {
    expect(cadenceChangesSince(root, undefined)).toEqual({
      off: "no previous run to compare against",
    });
  });

  it("is off, and says why, when the baseline is not in the checkout", () => {
    expect(cadenceChangesSince(root, "0123456789ab")).toEqual({
      off: "backend commit 0123456789ab is not in the checkout",
    });
  });
});
