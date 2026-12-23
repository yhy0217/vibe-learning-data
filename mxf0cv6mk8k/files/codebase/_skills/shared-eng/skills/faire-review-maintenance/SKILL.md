---
name: faire-review-maintenance
description: >
  Engineering rules for changing Faire Review itself (the code-review-orchestrator
  profile and the Python it runs). Use when adding or editing a `script:` operation
  on code-review-orchestrator.yaml, a file under
  faire-agentic-workflows/pr-ops/reviews/scripts/, or any other Python the Faire
  Review DAG invokes, or faire-review.manifest.json and the launcher it names.
  Trigger on "add a Faire Review script", "new orchestrator
  script: op", "code-review-orchestrator.yaml", or fixing
  "script must be executable", "faire-review.manifest.json", "launcher_api", or
  "min_faire_agent_version". Also use when the improve-faire-review eval loop
  adds or edits a `script:` Python file. Not for reviewing a PR, creating a
  reviewing skill, or wiring a new agent. Not a substitute for the
  improve-faire-review eval loop (prompt quality).
metadata:
  product_area: AI_TOOLS
  id: 4983002f-c22c-4fab-a771-9b3a97e6cc82
  version: 13
file_review_triggers:
  - "faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml"
  - "faire-agentic-workflows/pr-ops/evaluate-comment-acceptance.yaml"
  - "faire-agentic-workflows/pr-ops/reviews/scripts/**/*.py"
  - "faire-agentic-workflows/pr-ops/faire-review.manifest.json"
  - "faire-agentic-workflows/pr-ops/reviews/launcher/**"
scope_filter:
  paths:
    - "faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml"
    - "faire-agentic-workflows/pr-ops/reviews/scripts/**/*.py"
    - "faire-agentic-workflows/pr-ops/faire-review.manifest.json"
    - "faire-agentic-workflows/pr-ops/reviews/launcher/**"
---

# Faire Review maintenance

Faire Review is `faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml`.
Many of its DAG nodes are deterministic `script:` operations, not LLM prompts.
The executor **invokes those files directly via shebang** — it does not run
`python path.py`. A new `.py` that `git add` records as `100644` dies at that
node:

```text
Operation '<name>' script must be executable: <path>
(mark it with `chmod +x` and include a shebang such as `#!/usr/bin/env python3`)
```

That failure has shipped on Faire Review (`synthesize_same_head_findings.py`)
and on other workflows. Catch it here, before merge.

If you arrived from **improve-faire-review** Step 5 because that loop added or
edited a `script:` file, follow this section, then return to the eval loop.

## When you add or change a `script:` Python file

1. First line: `#!/usr/bin/env python3`.
2. `chmod +x` the file, then `git add` it. Confirm git mode is **`100755`** on
   the path you just added (scripts can live outside `reviews/scripts/`):

   ```bash
   git ls-files -s -- <path/to/your/script.py>
   ```

   The first field must be `100755`.

3. If `faire-agent-testing/` exists at the repo root, run the repo-wide guard
   (it walks every workflow `script:` path, including Faire Review). Use `uv`
   so the locked environment is used, not an ambient `pytest`:

   ```bash
   cd faire-agent-testing && uv run pytest tests/test_workflow_script_operations_executable.py
   ```

   If that directory is absent (this skill is installed in another repo), skip
   the guard — it only lives in the monorepo that hosts the test suite.

Helper modules that are only imported — never listed as `script:` — stay
`100644` (for example `review_filters.py`).

When you review a PR with this skill, read the mode from the diff instead of
running `git ls-files`:

- A new file shows `new file mode 100755` or `new file mode 100644` in its
  header.
- A mode change shows `old mode` and `new mode` lines.
- A modified file whose mode does not change shows its mode only at the end of
  its `index <a>..<b> 100755` line.

A PR can add a `script:` entry that points to a file the PR does not change.
The diff then shows no mode for that file. Do not guess the mode; the
repo-wide `test_workflow_script_operations_executable.py` guard checks it.

## Faire Review must work without Bash

Review agents may run without a shell (`FAIRE_AI_CLAUDE_NO_BASH`,
[VALI-265](https://linear.app/faire/issue/VALI-265/remove-bash-from-faire-review-agents-and-block-read-on-proc-and-the)).
Do not add prompt or skill text that asks review agents to run shell commands,
such as `git`, `grep`, `wc` or `cat`.

- When an agent needs data that only a command can give, compute it in a
  `script:` step and stage it under `.stored_answers/` for the agent to
  `Read`, as `fetch_pr_metadata` does for `review_base/`, `pr_base/` and
  `pr_full.diff`.
- For search, use the `Grep` and `Glob` tools.
- `script:` steps run in faire-agent, not in the agent's session, so they may
  still use git.
- Review skills in other repos may still say to run shell commands. The
  `perform_reviews` prompt tells agents with no shell tool to do the same job
  with `Read`, `Grep` and `Glob`, or lower their confidence; keep that rule.

`test_code_review_orchestrator_profile.py` fails when a rendered review prompt
or a review skill (one `discover_skills` selects, except this one) tells
agents to run a shell command, with or without backticks, or holds a
`bash`/`sh`/`shell`/`console` code block or a code-block line that starts
with a `$` prompt. Only a prohibition such as "Do not run `git show`" may
name a command.

## Launcher manifest (`faire-review.manifest.json`)

`faire agent faire-review` (the faire CLI, in Faire/frontend) fetches
shared-eng `main` into a cache. Then it reads
`faire-agentic-workflows/pr-ops/faire-review.manifest.json`, checks it, and
runs the launcher. Old CLI builds read the newest manifest, so a change here
can break them.

```json
{
  "launcher_api": 1,
  "launcher": "reviews/launcher/faire_review.py",
  "min_faire_agent_version": "v2026.10.08-174049"
}
```

| Field                     | Type             | Meaning                                                                                                                                                    |
| ------------------------- | ---------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `launcher_api`            | positive integer | Version of the launcher interface (see below). The CLI stops with an error if it does not support this value.                                              |
| `launcher`                | string           | Path to the launcher script, relative to the folder of the manifest. The file must exist and be executable (`100755` in git).                              |
| `min_faire_agent_version` | string           | Oldest Faire/ai-executor release tag (`vYYYY.MM.DD-HHMMSS`) that the launcher supports. The CLI stops with an error if the installed faire-agent is older. |

### Launcher interface (`launcher_api` 1)

The CLI promises the launcher only this:

- It runs the launcher with `--repo <path>`, `--user <id>` and
  `--summary-file <path>`.
- It passes every other argument that the user gave, unchanged.
- After the launcher exits, it reads the file at `--summary-file` (if the file
  exists) and sends it as telemetry.
- It returns the exit code of the launcher.
- Optionally, it sets `FAIRE_AGENT_BIN=<path>` to the faire-agent that it
  installed or chose. The launcher uses it when it names an executable file,
  else `faire-agent` on PATH, else `~/.local/bin/faire-agent/faire-agent`. The
  CLI does not reorder PATH, because that shadowed other tools (Homebrew, uv).
- It runs the launcher in its own process group and forwards SIGINT, SIGTERM
  and SIGHUP to it, once each. faire-agent runs in its own session, so only
  the launcher gets them, and it stops faire-agent's process group itself.

The launcher stops itself when its parent process exits. No process can
forward SIGKILL, so when the CLI is killed (for example by `timeout -k`), the
launcher sees its parent PID change (it checks once per second while the
review runs, and before each setup step) and takes the normal interrupt path: it stops faire-agent, removes the worktree and writes
the summary (exit code 130). This needs no stdin pipe, which would break with
stdin at `/dev/null` and in a terminal (SIGTTIN).

The launcher owns and documents all other flags. A new launcher flag needs no
CLI release and no `launcher_api` increase. Today the launcher
(`reviews/launcher/faire_review.py`) also accepts `--base <sha>`,
`--commit <sha>`, `--output <path>` and `--skill-timeout-seconds <n>` (passed
to the orchestrator as `skill_timeout_seconds`), and its module docstring documents
them, the exit codes and the steps. The launcher, not the CLI, checks for
`git`, `uv`, `faire-agent` and `ANTHROPIC_API_KEY`. Flags must be spelled in
full (`allow_abbrev=False`): the CLI passes user arguments through unchanged,
so a typo such as `--comm` must be an error, not a silent `--commit`.

The launcher never changes the user's checkout. It reviews in a temporary
detached worktree, because the orchestrator detaches HEAD (`checkout_sha`) and
deletes skill folders (`restore_trusted_skills`) in its working directory.
Uncommitted and untracked changes go into a snapshot commit that it makes with
a temporary index (`GIT_INDEX_FILE`) and `git commit-tree`; no ref points to
it. Untracked files in skill folders and in `.stored_answers` stay out of the
snapshot: they are local tooling, and an untracked skill copy would hide the
shared-eng skill of the same name. The repo's git hooks do not run in the
worktree (`GIT_CONFIG_COUNT` sets `core.hooksPath` for faire-agent and its
git calls). faire-agent runs in its own process group, and the launcher stops
that whole group (SIGTERM, then SIGKILL) before it removes the worktree: after
a normal run, and on SIGINT, SIGTERM or SIGHUP (a closed terminal). The
launcher removes only worktrees that it made: its own, and those of crashed
runs (the path is under the temp dir, matches `faire-review-<pid>-*/worktree`,
and the pid is gone). It never runs `git worktree prune`, which would also
drop the user's own worktrees whose folder is missing. The default base does
not fetch, so the launcher prints the base and its commit date.

The launcher reads two orchestrator outputs: `local_review.txt` and
`conflict/surviving_findings.json` (`orchestrator_artifacts()` in the
launcher). If you change those paths in `code-review-orchestrator.yaml`,
change the launcher too; a test renders the YAML and fails when they differ.
It also reads faire-agent's `operations.json` for the `skills` counts, and
starts the report with a warning when any `perform_reviews` skill failed or
timed out, so an incomplete review does not read as a clean one.

Keep these properties when you change the launcher. The tests in
`reviews/scripts/tests/test_faire_review_launcher.py` check them.

### Run summary (`--summary-file`)

The launcher writes this JSON object on success and on failure (also on a
usage error and on Ctrl-C). If `--summary-file` is missing, the launcher still
runs and writes no summary, so a manual run does not need the flag:

| Field                 | Type           | Meaning                                                                                                                                                                                                                            |
| --------------------- | -------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `launcher_api`        | integer        | `launcher_api` of the launcher that wrote the file.                                                                                                                                                                                |
| `shared_eng_sha`      | string or null | shared-eng commit that the launcher ran from.                                                                                                                                                                                      |
| `faire_agent_version` | string or null | Output of `faire-agent --version`, for example `v2026.10.09-183929`.                                                                                                                                                               |
| `repo`                | string or null | Repo name, from the `origin` URL (for example `frontend`).                                                                                                                                                                         |
| `base_sha`            | string or null | Diff base. `--base`, else `git merge-base origin/main <commit>` (`origin/HEAD` if there is no `origin/main`).                                                                                                                      |
| `commit_sha`          | string or null | Reviewed commit. `--commit`, else HEAD, or the snapshot commit.                                                                                                                                                                    |
| `snapshot`            | boolean        | True when the launcher reviewed a snapshot of uncommitted or untracked changes.                                                                                                                                                    |
| `changed_files`       | integer / null | Number of files in `git diff --name-only base commit`. `0` means that there was nothing to review (outcome `success`, no review).                                                                                                  |
| `outcome`             | string         | `success`, `review_failed` (faire-agent failed or wrote no report) or `setup_failed` (any earlier step).                                                                                                                           |
| `failure_step`        | string or null | Step that failed or was interrupted: `args`, `check_tools`, `repo`, `commit`, `snapshot`, `base`, `worktree`, `link_skills` or `review`. Null on success. An interrupt keeps the step that was running; the exit code is then 130. |
| `durations_ms`        | object         | `setup` (start to faire-agent start), `review` (faire-agent run), `total`, in milliseconds.                                                                                                                                        |
| `findings`            | object         | `total` surviving findings, and `by_severity`: counts per tier `P0`..`P3` (`finding_priority.severity_priority_level`), or `unknown`.                                                                                              |
| `skills`              | object or null | `perform_reviews` skills: `total`, `failed` (a timed-out skill counts too) and `timed_out` (hit `--skill-timeout-seconds`). From faire-agent's `operations.json`; also set when the review failed. Null when that file is missing. |

Fields that the launcher did not get to before a failure are null. Adding a
field is safe. Removing or renaming a field breaks the telemetry consumer
(CREV-490), so change it there first.

Rules:

1. The CLI ignores keys that it does not know. You can safely add an optional
   key, that is, a key that an old CLI can ignore.
2. **Increase `launcher_api` when you add a key that the CLI must read, remove
   or rename a key, change what a key means, or change the launcher interface
   above.** Then an old CLI stops with an error and does not ignore the change.
   Before you merge an increase, make sure that a faire CLI release supports the
   new value.
3. Set `min_faire_agent_version` to a real release tag of Faire/ai-executor.
   When the launcher or the orchestrator needs a new faire-agent fix, use the
   first release that contains that fix. Do not decrease it.

The current `min_faire_agent_version` is the first release that contains
Faire/ai-executor commit `5777cf7` (`timeout_seconds` can be a template, used
by `perform_reviews` with `skill_timeout_seconds`).

Run the manifest test after you change the manifest or the launcher:

```bash
cd faire-agentic-workflows && uv run pytest pr-ops/reviews/scripts/tests/test_faire_review_manifest.py
```

## Post-merge evaluator: local findings (`evaluate-comment-acceptance.yaml`)

The evaluator runs after a PR merges and judges each review comment against
the merged code. It also judges findings from **local** faire-review runs,
which never become GitHub comments (CREV-540):

1. `fetch_local_findings` (after `fetch_pr_metadata`, PR mode only) calls PR
   Bot `GET /external/faire-review/local-findings` with the PR's repo, head
   branch, the newest 100 commit SHAs (`pr_summary.json` `commit_shas`, plus
   `head_sha`; capped so the URL stays under 8 KB) and
   `author_github_login`. Auth is the same `PR_BOT_AUTH_TOKEN` as the verdict
   poster. PR Bot maps the GitHub login to the Faire user and keeps only the
   PR author's runs. The response must echo `author_github_login`, or the
   step keeps no runs. It is fail-open: any problem writes `{"runs": []}`,
   so a PR with no local runs behaves exactly as before.
2. `stage_pr_comments --local-findings` appends each **posted** finding (the
   ones the developer saw) with tool, author and source
   `faire-review-local`, keeping `finding_id`. Filtered findings are skipped.
3. `cluster_concerns` merges the same concern across runs (one shared
   author, so never with CI `faire-review` comments).
   `prepare_concern_representatives` makes the newest run's finding the
   representative, so a concern is judged once, on its latest wording.
4. The judge prompts tell the judge that a local finding's lines come from
   an earlier local snapshot (a commit only on the developer's machine), so
   it must find the code by its content.
5. `post_acceptance_verdicts` sends `finding_id` and no `comment_url` for
   these rows, in their own batches: a rejected local batch is counted in
   `local_failed` and never drops PR-comment verdicts.

Known gaps: every matching run is judged, including runs made before the PR
was opened (that is normal). A branch-only match can pull in runs from an
older PR that reused the same branch name; SHA matches are tagged
`match: "sha"`, branch-only ones `match: "branch"`. A local run whose branch
never became a merged PR gets no verdict.

## What this skill is not

Prompt-quality / noise calibration of Faire Review is **improve-faire-review**.
Still apply the chmod rules above when that loop changes a `script:` file.
Authoring a brand-new agent profile is **ai-create-agent**.
