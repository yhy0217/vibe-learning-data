# Running the orchestrator in SHA mode

The eval runs the `code-review-orchestrator` profile against a frozen `(base_sha,
commit_sha)` diff. SHA mode only makes sense with `mode=local` — there is no PR to post to,
so the deliverable is the on-disk findings, not GitHub comments.

`scripts/run_orchestrator.sh <repo> <commit_sha> <base_sha>` wraps all of this. This file
documents what it does so you can debug or run it by hand.

## Prerequisites

- **`faire-agent`** binary (see "Locating the runner" below).
- **`ANTHROPIC_API_KEY` in the environment.** The orchestrator profile sets
  `client_type: claude`, so its prompt stages run on the Claude SDK (`claude-haiku-5-5`
  at `effort: medium` by default, `claude-sonnet-5-5` at `effort: high` for
  `perform_reviews` and `cursor_review`). `grade_fixture.py` derives its profile from
  the orchestrator and also runs on the Claude SDK (`client_type: claude`), so both
  `run_local.py` and `grade_fixture.py` require `ANTHROPIC_API_KEY` and do not need a
  Cursor key or `OPENAI_API_KEY` / `CODEX_API_KEY`.
- **`gh`** authenticated for the target repo (used by `resolve_comment.py`).
- **`uv`** on PATH: the orchestrator's `discover_skills` and `compute_review_sets` scripts run
  under `uv run --script`; without it a pass ends after metadata with no findings.

## The command

```bash
faire-agent execute-profile \
  <shared-eng>/faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml \
  --working-dir <target-repo-checkout> \
  --output <artifact-dir>/operations.json \
  --template-var "repo=<repo>" \
  --template-var "commit_sha=<full-40-char-sha>" \
  --template-var "base_sha=<full-40-char-ancestor-sha>" \
  --template-var "mode=local"
```

Key points:

- **`--working-dir` is the _target_ repo** (e.g. `../backend`, `../frontend`), not
  `shared-eng`. The orchestrator fetches and checks out the SHAs there, computes
  `git diff base..commit`, and discovers review skills from that repo's `.agents/skills/`.
- **The profile lives in `shared-eng`.** This is the file you edit between runs.
- SHAs must be **full 40-char hex**, and `base_sha` must be an **ancestor** of `commit_sha`
  (`checkout_sha` rejects non-ancestor pairs before any model call). If a comment-derived
  pair is rejected, recompute the base with `git merge-base <base> <commit>` in the target repo.

## Locating the runner

`faire-agent` is a PyInstaller binary, not on PyPI. The distribution unpacks to a
`faire-agent/` **directory** whose actual binary is `faire-agent/faire-agent`, so a local
install commonly lives at `~/.local/bin/faire-agent/faire-agent` (the `~/.local/bin/faire-agent`
path is the bundle dir, not the binary). The wrapper checks, in order:

1. `command -v faire-agent`
2. `~/.local/bin/faire-agent/faire-agent` (bundle layout)
3. `~/.local/bin/faire-agent` (only if it's a regular file)
4. `/tmp/faire-agent/faire-agent/faire-agent`

It requires a regular file (`-f`), not just `-x` — a directory passes `-x` and would be
picked by mistake. If it's missing, download the latest release asset for your platform from
`Faire/ai-executor` (the Buildkite pipeline fetches `faire-agent-linux-x86_64.tar.gz`; on
macOS use the corresponding darwin asset), extract it, and drop the binary on your PATH or
at `~/.local/bin/faire-agent`. The release download needs a GitHub token with access to
`Faire/ai-executor`.

## Artifact locations

Everything lands under the artifact directory:

```text
<target-repo>/.stored_answers/code-review-orchestrator/<repo>_sha_<short12>/
```

`<short12>` = first 12 hex chars of the canonicalized `commit_sha`. Inside:

- `conflict/surviving_findings.json` — **the final findings** (what grading reads).
- `conflict/filtered_findings.json` — everything suppressed, with `grading_outcome`.
- `local_review.txt` — human-readable render of the survivors.
- `findings/`, `graded/`, `dedup/`, `grading/` — per-stage intermediates (see
  `orchestrator-pipeline.md`).
- `operations.json` — the `--output` dump: per-op status, timing, and a `run_id`.

The wrapper wipes `<target-repo>/.stored_answers/` before each run for a clean slate (a
stale artifact from a previous run would otherwise mask a fresh failure), and symlinks
`shared-eng` skills into the target repo's `.agents/skills/` so skill discovery matches
production.

## Grading-only fixture (`grade_fixture.py`)

When the lever is `grade_finding` and `perform_reviews` will not re-emit the posted
comment, do not wait on a full SHA-mode pass. `scripts/grade_fixture.py` prepares a
detached throwaway checkout at `commit_sha`, writes the fixture into
`dedup/surviving_findings.json` under the layout above, copies `pr.diff` from
`git diff base...commit`, and runs a four-op profile:

`resolve_target_id` → `prepare_grading_inputs` → `grade_finding` → `merge_grading_verdicts`

`faire-agent execute-profile` has no `--start-at`; the helper slices those four ops out of
the orchestrator yaml at each `--prompt-ref` so you can A/B `main` against a grader
branch. `--dry-run` prints the generated profile and commands without calling the model.
The helper never checks out your feature-branch worktree — it adds its own detached
worktree under `.local/improve-faire-review/worktrees/`.

## Evaluating a change to a reviewing skill (`SKILL_PATCH`)

If the fix you're evaluating is a **reviewing skill that lives in the target repo** (e.g.
`backend/.agents/skills/<name>/SKILL.md`), you can't just commit it on a branch and run: the
wrapper checks out the historical `commit_sha`, and so does faire-agent's `checkout_sha`, so
a committed branch edit is reverted and the run silently uses the _old_ skill — a false pass.

Instead, capture your skill edit as a patch and pass it via `SKILL_PATCH`:

```bash
# generate the patch against the skill as it exists at commit_sha
SKILL_PATCH=/tmp/skill.patch \
  run_orchestrator.sh <repo> <commit_sha> <base_sha>
```

An uncommitted edit does not survive either: the orchestrator's `restore_trusted_skills` step
(CREV-279) resets every skill directory the target repo tracks to `base_sha` before reviewing.
So the wrapper bakes the patch into two local-only commits: an eval base (`base_sha` with the
patched skill) and an eval head (a child of it whose tree is `commit_sha`'s with the same
patched skill), and replays that pair. The restore then puts back the patched skill, and the
reviewed diff is still the PR's own. Each pass builds fresh eval commits, so the 3-run loop is
idempotent, and nothing is pushed. `SKILL_PATCH` may be relative (resolved from where you
invoke the wrapper) or absolute. The patch must apply against the skill as it exists at
`commit_sha` — generate it with a `git diff` while the target repo is checked out there.
Shared skills symlinked from shared-eng are not git blobs in the target and need no patch.
The patch may only touch `.agents/`, `.claude/` or `.cursor/skills/<name>/` directories, and the
wrapper refuses a PR that changes the patched skill itself, since baking the patch into both
eval commits would hide that change from the review.

> First-run check: the exact artifact path and the `run_id` field name are worth confirming
> on the very first real run, since they depend on the installed `faire-agent` version. The
> wrapper prints the resolved artifact directory; verify `conflict/surviving_findings.json`
> exists there before grading.
