---
name: running-frontend-checks
description: Use when running `yarn nx tsc`, `yarn nx lint`, `yarn nx test`, `yarn nx affected -t ...`, or otherwise validating frontend changes. Triggers - "run tsc", "typecheck", "lint the changes", "verify the build", "run the failing tests", "re-run nx affected". Covers how to capture expensive command output to `$TMPDIR` once and iterate from disk instead of re-running. Scope - iteration efficiency only; for Nx flag semantics and the dep graph see the `monorepo-execution-basics` skill in the `Faire/frontend` repo, and for test-writing see the `writing-unit-tests` skill there.
metadata:
  id: 2be88357-4557-412e-b611-6a3ca662294f
  product_area: FRONTEND_TOOLING
  version: 2
---

# Running Frontend Checks

> **Scope:** This skill is about _how to run_ expensive validation commands efficiently — capture once, iterate from disk, scope tightly. For _what flags do what_ and _which projects depend on which_, load the `monorepo-execution-basics` skill in the `Faire/frontend` repo instead. The two skills are complementary, not overlapping.

Frontend validation commands (`test`, `lint`, `tsc`) are expensive — a single `yarn nx test` can take several minutes, and an unscoped `yarn nx affected` can take much longer. When iterating on failures, **re-reading the output of a prior run is always cheaper than re-running the command**. This skill covers how to run these commands once, capture the output, and work off the captured output until you actually need fresh results.

## Golden rule: capture once, read many times

Every test/lint/tsc invocation should write its output to a file in `$TMPDIR`. Subsequent reads (scanning for the next error, counting failures, checking a stack trace) should use `Read` / `Grep` on that file — not a new command.

```bash
# ✅ Capture stdout + stderr to a file in $TMPDIR, then work from the file
yarn nx test retailer --testFile src/foo/__tests__/bar.test.ts > "$TMPDIR/fe-check-test.log" 2>&1
```

Then use `Read` to view sections and `Grep` to locate failures:

```text
Grep "FAIL|✕|Error:" $TMPDIR/fe-check-test.log
Read $TMPDIR/fe-check-test.log (offset/limit around the failure)
```

Only re-run the command when the underlying code has actually changed and you need fresh results. Do **not** re-run because you want to "see the output again" — that output is already on disk.

## When this pattern applies (and when it doesn't)

This pattern is for **expensive** commands only — anything slow (more than a few seconds) or with lots of output (hundreds of lines) that you may need to re-scan to find failures or trace errors. Typical candidates:

- `yarn nx test`, `yarn nx lint`, `yarn nx tsc`, `yarn nx affected ...`
- `yarn nx build` / other builds
- Any command measured in tens of seconds or more, or any command whose output exceeds what fits comfortably in context

**Do not** redirect output for cheap, fast, or small-output commands. Just run them and let the output come back inline:

- `ls`, `pwd`, `which`, `--version` queries
- `git status`, `git diff`, `git log`, `git branch`
- Single-file reads (`Read`), single `Grep` calls
- One-off small scripts that finish in well under a second

Redirecting these creates clutter, an extra cleanup step, and no benefit — you read the output once and move on. Rule of thumb: if re-running the command would be essentially free, don't bother writing it to a file.

## Temp file location and naming convention

All scratch log files **must** be written under **`$TMPDIR`** with the prefix **`fe-check-`** and the extension **`.log`**. Full shape: `$TMPDIR/fe-check-<name>.log`.

Why `$TMPDIR`?

- It is per-user and per-session — no collisions with other users on shared machines, no risk of leaking into the repo.
- It is on the sandbox's writable allowlist by default, so writes don't trip permission prompts.
- The repo working directory stays clean — scratch logs never sit next to source files or accidentally land in a commit.

Why a shared `fe-check-` prefix? So cleanup is a single safe glob (`rm "$TMPDIR"/fe-check-*.log`) that cannot accidentally match other tools' logs sitting in the same directory.

**Standard names for the common single-run case:**

- `$TMPDIR/fe-check-tsc.log`
- `$TMPDIR/fe-check-lint.log`
- `$TMPDIR/fe-check-test.log`
- `$TMPDIR/fe-check-affected.log` — for combined `nx affected -t tsc,lint,test` runs

### Retaining multiple logs

The default is to overwrite: re-running a command replaces the log at the same path. But if you'd rather keep a previous log around — because you haven't finished reading it, you want to compare re-runs, or you just don't want to lose it yet — it's fine to keep multiple logs at once. Pick any suffix that makes the distinction obvious:

- `$TMPDIR/fe-check-test.log`, `$TMPDIR/fe-check-test-1.log`, `$TMPDIR/fe-check-test-2.log` — sequential re-runs.
- `$TMPDIR/fe-check-test-retailer.log`, `$TMPDIR/fe-check-test-brand-portal.log` — different scopes.
- `$TMPDIR/fe-check-test-before.log`, `$TMPDIR/fe-check-test-after.log` — before/after a fix.

Rules for multi-file use:

- Every file still lives in `$TMPDIR` and starts with `fe-check-` so the cleanup glob catches it.
- Short, descriptive suffixes. Avoid timestamps and PIDs — they defeat stable, predictable re-reads.
- One command → one file; don't split a single command's output across multiple files.
- Delete older logs once you're done with them — don't let the set grow unbounded.

### Other rules

- One command per file. Overwrite (`>`), don't append (`>>`) — stale output mixed with fresh output is worse than no output.
- **Always redirect both streams** with `> "$TMPDIR/fe-check-<name>.log" 2>&1`. Jest, ESLint, and tsc all write errors to stderr; dropping stderr means you'll miss the actual failures.
- Never write scratch logs into the repo working directory — that pollutes the workspace, risks accidental commits, and on some sandbox configurations triggers extra write-permission prompts. `$TMPDIR` is the right home for these files.

## Running in the background for long commands

For commands expected to take longer than ~30 seconds, pass `run_in_background: true` to the `Bash` tool so you can continue other work while waiting. This is a **tool parameter, not shell syntax** — don't append `&` or use `nohup`. The same redirection still applies (`> "$TMPDIR/fe-check-test.log" 2>&1`); while the command runs, inspect progress with `Read` on the log file, or with `BashOutput` on the shell ID the tool returned.

If you start a background run, do **not** start a second identical run "just to be sure" — wait for the first one.

## Scoping to reduce wall time

Before capturing output, scope the command as tightly as you can. A well-scoped run that completes in 30s beats a broad run that takes 10 minutes and then needs to be re-run after a fix. Narrow first, then widen on green (step 5 of the [iteration workflow](#iteration-workflow)).

For the CLI semantics of `yarn nx test`, `--testFile` vs `--testPathPatterns`, single-test filtering, and how flags forward through Nx's `--` separator, see the `writing-unit-tests` and `monorepo-execution-basics` skills in the `Faire/frontend` repo. This skill covers only the iteration-side concern: capture once to `$TMPDIR`, read from disk, re-run scoped narrowly.

Canonical invocations — pick the narrowest that covers your change, then drop in the redirect:

### Unit tests

```bash
# Narrowest: single test file
yarn nx test <project> --testFile <project-relative/file.test.ts> > "$TMPDIR/fe-check-test.log" 2>&1

# Broader: affected across the repo (last-resort, slow)
yarn nx affected -t test --base=<parent-branch> -- --testPathPatterns="<area>" > "$TMPDIR/fe-check-test.log" 2>&1
```

### TypeScript

`tsc` has no file-level scoping — always per-project:

```bash
yarn nx tsc <project> > "$TMPDIR/fe-check-tsc.log" 2>&1
```

### Lint

```bash
yarn nx lint <project> -- --quiet > "$TMPDIR/fe-check-lint.log" 2>&1
```

### Combined (final check)

When finalizing a change, run all three `affected` targets together — one Nx configuration pass amortized over three targets beats three separate runs:

```bash
yarn nx affected -t tsc,lint,test --base=<parent-branch> -- --quiet --testPathPatterns="<area>" > "$TMPDIR/fe-check-affected.log" 2>&1
```

If the combined run's grep step comes up empty when failures clearly exist, the `--`-forwarded flags may be interfering with one of the three targets — re-run the offending target alone into its own log. See the `monorepo-execution-basics` skill in the `Faire/frontend` repo for flag-forwarding details.

## Iteration workflow

1. **Run once, capture to file** with `> "$TMPDIR/fe-check-<kind>.log" 2>&1`.
2. **Locate failures in the log** with `Grep` before reading the whole file:
   - Tests: `Grep "FAIL|✕|●" $TMPDIR/fe-check-test.log` — matches Jest's default reporter (file headers, individual `it()` failures, and per-suite summaries). Drop the alternation entirely if you've changed reporters and these glyphs don't appear in your output.
   - tsc: `Grep "error TS" $TMPDIR/fe-check-tsc.log` — TypeScript diagnostics always have the form `error TS####: …`, so this is reliable across reporter versions.
   - lint: `Grep "\s+error\s+" $TMPDIR/fe-check-lint.log` — match the severity column with whitespace on both sides so it doesn't also catch words like `errored` or substrings like `error.message` in stack traces. The `--quiet` flag (recommended below) already suppresses warnings, so any remaining match is an actual rule violation.
3. **Read targeted sections** of the log with `Read` and `offset` / `limit` — don't slurp the whole file into context unnecessarily.
4. **Fix the code**, then **re-run only the narrowest command** that covers the fix (e.g. the single failing test file), capturing to the same log path.
5. **When the scoped command is green**, widen the scope (project → affected) for a final check.

Do not iterate by re-running the broad command on every fix attempt — each cycle eats minutes. Drive to green on the narrowest possible scope first.

## Reading large logs

Test and lint logs can easily exceed thousands of lines. A few habits keep context usage low:

- Use `Grep` with `-C 3` or `-A 20` to get just the relevant context around a failure rather than reading the full file.
- When a single failure spans a long stack trace, read ~40 lines starting at the failure line using `Read` with `offset` + `limit`.
- Count failures with `Grep` `output_mode: "count"` before deciding whether to fix one-by-one or step back and rethink.

## Common pitfalls

- **Piping to `tee` unnecessarily**: `| tee file` prints to stdout _and_ writes to the file, which just spams your console. Prefer pure redirection (`> file 2>&1`).
- **Forgetting `2>&1`**: Jest/tsc errors go to stderr. Without `2>&1` the log looks clean while the terminal showed errors that are now gone.
- **Running an unscoped `yarn nx test <project>`**: Full project test suites (e.g. `brand-portal:test`) can take ~1 hour. Scope first — see [Scoping to reduce wall time](#scoping-to-reduce-wall-time).
- **Re-running `nx affected` to "see the output again"**: The output is in `$TMPDIR/fe-check-affected.log`. Read it.
- **Appending instead of overwriting**: Stale output from a previous run mixed with fresh output makes it impossible to tell which failure is current. Use `>`, not `>>`.
- **Writing scratch logs without the `fe-check-` prefix**: A log named `test-output.log` or `test.log` won't be caught by the cleanup glob and can collide with unrelated files in `$TMPDIR`. Always use the prefix.
- **Writing scratch logs into the repo**: pollutes the working directory and risks an accidental commit. Use `$TMPDIR` instead.
- **Leaving stray log files**: At the end of the task, delete every `$TMPDIR/fe-check-*.log` — they're scratch, not artifacts.

## Cleanup

Scratch logs live in `$TMPDIR`, never in the repo, so there's no risk of an accidental commit — but still clean them up so the next session starts from a clean slate and `$TMPDIR` doesn't accumulate stale output.

When the task is done and checks are green, remove all scratch logs in one safe glob. The `fe-check-` prefix guarantees this will not match any other files:

```bash
rm "$TMPDIR"/fe-check-*.log
```

If no matching files exist, `rm` errors — that's fine and means there's nothing to clean up. Sanity-check what will be removed first if you want to be explicit:

```bash
ls -1 "$TMPDIR"/fe-check-*.log 2>/dev/null
```

Do **not** broaden the glob (e.g. `rm "$TMPDIR"/*.log`) — that can match other tools' logs sitting in the same directory. Avoid `rm -f` here too: the `-f` would silence shell-level errors (like "no matches"), but it also swallows any real permission or I/O errors and doesn't reduce Claude Code permission prompts, so it's strictly a downside.

## Related skills

These sibling skills live in the `Faire/frontend` repo, where this skill is typically used. The skill names are resolvable from the agent's skill list when working in that repo — no path needed:

- `writing-unit-tests` — test-writing guidelines.
- `monorepo-execution-basics` — `nx affected` and project structure.
- `brand-portal-unit-tests` — brand-surface test utilities.
