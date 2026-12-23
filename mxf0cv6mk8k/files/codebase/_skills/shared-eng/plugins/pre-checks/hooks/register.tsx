import { atom, read, update } from "claude-code";
import type { EngineInterface, Register } from "claude-code";

import type { PreCheckGate, PreCheckRow } from "../types";
import {
  RULES_FILE,
  failureText,
  lastLines,
  matchRules,
  parseRules,
  reminderText,
  substitute,
} from "./rules";
import type { Rule } from "./rules";

type Engine = EngineInterface;

const PANE = "pre-checks";
const RULES_TTL_MS = 30_000;
const STATS_KEY = "stats";

// Change a tag when the value's fields change: it declines what an earlier
// version stored, which outlives a reload.
const rows = atom({ plugin: "pre-checks", key: "rows" } as const, [], {
  shape: "rows-1",
});
const gate = atom(
  { plugin: "pre-checks", key: "gate" } as const,
  { allowed: 0, denied: 0 },
  { shape: "gate-1" },
);

type RepoRules = { at: number; rules: Rule[] };

// Module variables start over on a reload; the pane's rows and the stats do not.
let sessionCwd = "";
const rootByDir = new Map<string, string | null>();
const rulesByRoot = new Map<string, RepoRules>();
const reminded = new Set<string>();
// Result per rule, file and content hash; `note` is what the model is told.
type Settled = { status: "passed" | "failed"; ms?: number; note?: string };
const settled = new Map<string, Settled>();
// The content hash whose failure the model was last told, per rule and file.
const toldHash = new Map<string, string>();
// Files whose check failed and has not passed since (for `fixed_before_push`).
const failedBefore = new Set<string>();
const inFlight = new Set<string>();
// An edit that lands while its check runs: check again once that one ends.
const dirty = new Set<string>();
const fired = new Set<string>();
const pendingNotes: string[] = [];

const dirOf = (file: string): string =>
  file.slice(0, file.lastIndexOf("/")) || "/";

/** Counters kept across sessions: low-cardinality, safe to forward later. */
let bumpQueue: Promise<void> = Promise.resolve();
function bump($: Engine, counter: string, by = 1): Promise<void> {
  // One at a time: overlapping read-then-write calls would lose increments.
  bumpQueue = bumpQueue
    .then(async () => {
      const stats = ((await $.store.get(STATS_KEY)) ?? {}) as Record<
        string,
        number
      >;
      await $.store.set(STATS_KEY, {
        ...stats,
        [counter]: (stats[counter] ?? 0) + by,
      });
    })
    .catch(() => undefined);
  return bumpQueue;
}

async function repoRoot($: Engine, file: string): Promise<string | null> {
  const dir = dirOf(file);
  if (rootByDir.has(dir)) return rootByDir.get(dir) ?? null;
  let root: string | null = null;
  try {
    const out = await $.process.run(["git", "rev-parse", "--show-toplevel"], {
      cwd: dir,
      timeoutMs: 5000,
    });
    root = out.exitCode === 0 ? out.stdout.trim() : null;
  } catch {
    // A new file's directory may not exist yet: fall back to the session's.
    root =
      sessionCwd !== "" && file.startsWith(`${sessionCwd}/`)
        ? sessionCwd
        : null;
  }
  rootByDir.set(dir, root);
  return root;
}

async function rulesFor($: Engine, root: string): Promise<Rule[]> {
  const now = await $.clock.now();
  const held = rulesByRoot.get(root);
  if (held !== undefined && now - held.at < RULES_TTL_MS) return held.rules;
  let rules: Rule[] = [];
  try {
    const text = await $.fs.read(`${root}/${RULES_FILE}`);
    const parsed = parseRules(text as string);
    rules = parsed.rules;
    for (const error of parsed.errors)
      $.ui.log(`pre-checks: ${error}`, { to: "debug" });
    rulesByRoot.set(root, { at: now, rules });
  } catch {
    // No rules file: this repo gets nothing now, and is looked at again after
    // the TTL so a file added later, or a failed read, is picked up.
    rulesByRoot.set(root, { at: now, rules: [] });
  }
  return rules;
}

/** The file's path inside `root`, through a symlink if need be; else null. */
async function realFile(
  $: Engine,
  root: string,
  file: string,
): Promise<string | null> {
  if (file.startsWith(`${root}/`)) return file;
  try {
    const { realPath } = await $.fs.stat(file, { resolve: true });
    return typeof realPath === "string" && realPath.startsWith(`${root}/`)
      ? realPath
      : null;
  } catch {
    return null;
  }
}

async function setRow($: Engine, row: PreCheckRow): Promise<void> {
  await update($, rows, (list) =>
    [...list.filter((r) => r.key !== row.key), row].slice(-100),
  );
  const list = await read($, rows);
  const failed = list.filter((r) => r.status === "failed").length;
  const running = list.filter((r) => r.status === "running").length;
  const passed = list.filter((r) => r.status === "passed").length;
  $.ui.status(
    failed > 0
      ? `pre-checks: ${failed} failed`
      : running > 0
        ? `pre-checks: ${running} running`
        : passed > 0
          ? `pre-checks: ${passed} passed`
          : undefined,
  );
}

/** Runs one rule's check in the background; never awaited by the edit. */
async function runCheck(
  $: Engine,
  root: string,
  rule: Rule,
  file: string,
  relPath: string,
): Promise<void> {
  if (!rule.run) return;
  const key = `${rule.id}|${relPath}`;
  if (inFlight.has(key)) {
    dirty.add(key);
    return;
  }
  inFlight.add(key);
  try {
    const hashed = await $.process.run(["git", "hash-object", file], {
      cwd: root,
      timeoutMs: 5000,
    });
    const hash = hashed.stdout.trim();
    const known = settled.get(`${key}|${hash}`);
    if (known !== undefined) {
      await report($, key, rule, relPath, hash, known);
      return;
    }
    await setRow($, { key, ruleId: rule.id, path: relPath, status: "running" });
    const started = await $.clock.now();
    const out = await $.process.run(substitute(rule.run.argv, file), {
      cwd: root,
      timeoutMs: rule.run.timeoutSec * 1000,
    });
    const ms = (await $.clock.now()) - started;
    const status = out.exitCode === 0 ? "passed" : "failed";
    await bump($, "checks_run");
    await bump($, `checks_${status}`);
    // The file changed while this ran: its result may describe either content,
    // so it is dropped, not cached or told. The re-check below reports.
    if (dirty.has(key)) return;
    const result: Settled = {
      status,
      ms,
      note:
        status === "failed"
          ? failureText(
              rule,
              relPath,
              out.exitCode,
              lastLines(`${out.stdout}\n${out.stderr}`.trim()),
            )
          : undefined,
    };
    settled.set(`${key}|${hash}`, result);
    await report($, key, rule, relPath, hash, result);
  } catch (error) {
    // A check that cannot run is dropped, never reported as a failure.
    $.ui.log(`pre-checks: ${rule.id} could not run: ${String(error)}`, {
      to: "debug",
    });
    await update($, rows, (list) => list.filter((r) => r.key !== key));
  } finally {
    inFlight.delete(key);
    if (dirty.delete(key)) void runCheck($, root, rule, file, relPath);
  }
}

/** Shows a result and, once per content, tells the model about a failure. */
async function report(
  $: Engine,
  key: string,
  rule: Rule,
  relPath: string,
  hash: string,
  result: Settled,
): Promise<void> {
  const row = { key, ruleId: rule.id, path: relPath, status: result.status };
  if (result.status === "failed") {
    if (toldHash.get(key) !== hash && result.note) {
      toldHash.set(key, hash);
      pendingNotes.push(result.note);
    }
    failedBefore.add(key);
    await setRow($, { ...row, ms: result.ms, tail: result.note });
    $.ui.toast(`pre-checks: ${rule.id} failed on ${relPath}`);
  } else {
    toldHash.delete(key);
    if (failedBefore.delete(key)) await bump($, "fixed_before_push");
    await setRow($, { ...row, ms: result.ms });
  }
}

/** What the model should read after an edit lands; starts checks off-path. */
async function editNotes($: Engine, file: string): Promise<string[]> {
  const t0 = await $.clock.now();
  const notes = pendingNotes.splice(0);
  try {
    const root = await repoRoot($, file);
    const real = root === null ? null : await realFile($, root, file);
    if (root !== null && real !== null) {
      const relPath = real.slice(root.length + 1);
      for (const rule of matchRules(await rulesFor($, root), relPath)) {
        const firstTouch = !reminded.has(`${root}|${rule.id}`);
        if (rule.remind && firstTouch) {
          reminded.add(`${root}|${rule.id}`);
          notes.push(reminderText(rule, relPath));
          await bump($, "reminders_injected");
          await setRow($, {
            key: `${rule.id}|${relPath}`,
            ruleId: rule.id,
            path: relPath,
            status: "reminded",
          });
        }
        if (rule.remind || rule.run)
          void $.ui.open({ id: PANE, title: "Pre-checks" });
        if (rule.run) void runCheck($, root, rule, real, relPath);
        if (!fired.has(`${root}|${rule.id}`)) {
          fired.add(`${root}|${rule.id}`);
          await bump($, "rules_fired");
        }
      }
    }
  } catch (error) {
    $.ui.log(`pre-checks: classify failed: ${String(error)}`, { to: "debug" });
  }
  await bump($, "edit_hook_ms", (await $.clock.now()) - t0);
  await bump($, "edit_hook_calls");
  return notes;
}

export const register: Register = (on) => {
  on("session.start", async ($, e, next) => {
    sessionCwd = e.cwd;
    await $.command.register({
      name: "pre-checks",
      description:
        "Open the pre-checks pane; `/pre-checks stats` prints counters",
    });
    return next(e);
  });

  on("command.run", { command: "pre-checks" }, async ($, e) => {
    if (e.args.trim() === "stats") {
      const stats = ((await $.store.get(STATS_KEY)) ?? {}) as Record<
        string,
        number
      >;
      const lines = Object.entries(stats).map(([k, v]) => `${k}: ${v}`);
      return {
        text:
          lines.length > 0 ? lines.join("\n") : "No pre-checks activity yet.",
      };
    }
    await $.ui.open({ id: PANE, title: "Pre-checks" });
    return { text: "Pre-checks pane opened." };
  });

  // Edit and Write: classify the path, remind the model on first touch, start
  // the rule's check in the background. The edit itself is never held up.
  on("tool.call", { tool: "Edit" }, async ($, e, next) => {
    const ran = await next(e);
    if (ran.deny !== undefined) return ran;
    const notes = ran.isError === true ? [] : await editNotes($, e.file_path);
    return notes.length > 0
      ? { ...ran, context: [...(ran.context ?? []), ...notes] }
      : ran;
  }).catch(($, e, next) => next(e));

  on("tool.call", { tool: "Write" }, async ($, e, next) => {
    const ran = await next(e);
    if (ran.deny !== undefined) return ran;
    const notes = ran.isError === true ? [] : await editNotes($, e.file_path);
    return notes.length > 0
      ? { ...ran, context: [...(ran.context ?? []), ...notes] }
      : ran;
  }).catch(($, e, next) => next(e));

  // Failures of background checks reach the model on its next tool call too.
  on("tool.call", { tool: "Bash" }, async ($, e, next) => {
    const ran = await next(e);
    if (/(^|[;&|\s])git\s+(-C\s+\S+\s+)?push\b/.test(e.command)) {
      // The gate is a settings hook (`classic.PreToolUse`) beneath this one:
      // its block arrives as an errored result carrying the hook's message,
      // not as `deny`. A push that fails for another reason is not the gate's.
      const reason =
        ran.deny ??
        (ran.isError === true && typeof ran.text === "string"
          ? ran.text
          : undefined);
      const denied =
        ran.deny !== undefined ||
        (reason !== undefined && /pre-push validation/i.test(reason));
      await update($, gate, (g) => ({
        allowed: g.allowed + (denied ? 0 : 1),
        denied: g.denied + (denied ? 1 : 0),
        lastDenied: denied ? String(reason).slice(0, 300) : g.lastDenied,
      }));
      await bump($, denied ? "push_denied" : "push_allowed");
    }
    // A denied call (a push the gate blocked) keeps the notes for the next one.
    if (ran.deny !== undefined) return ran;
    const notes = pendingNotes.splice(0);
    if (notes.length === 0) return ran;
    return { ...ran, context: [...(ran.context ?? []), ...notes] };
  }).catch(($, e, next) => next(e));

  on("ui.render", { component: "Pane", requestId: PANE }, async ($, e) => {
    const { Box, Text } = $.ui.resolve(e);
    const list = await read($, rows);
    const pushes = await read($, gate);
    const room = Math.max(1, (e.viewport?.rows ?? 24) - 6);
    const mark = {
      reminded: "note",
      running: "runs",
      passed: "pass",
      failed: "FAIL",
    };

    return (
      <Box flexDirection="column">
        {list.length === 0 && <Text dimColor>No rules fired yet.</Text>}
        {list.slice(-room).map((r) => (
          <Text dimColor={r.status === "passed"}>
            {`${mark[r.status]} ${r.ruleId} ${r.path}${r.ms !== undefined ? ` ${(r.ms / 1000).toFixed(1)}s` : ""}`}
          </Text>
        ))}
        <Text dimColor>
          {`push gate: ${pushes.allowed} allowed, ${pushes.denied} denied${pushes.lastDenied ? ` (last: ${pushes.lastDenied})` : ""}`}
        </Text>
      </Box>
    );
  });
};
