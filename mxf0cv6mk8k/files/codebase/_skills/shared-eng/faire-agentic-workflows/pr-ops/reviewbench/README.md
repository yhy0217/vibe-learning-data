# Faire Review on ReviewBench

Scripts to run Faire Review (`code-review-orchestrator.yaml`) on
[ReviewBench](https://review-bench.ai), an open benchmark of 219 public pull
requests with expert findings. Use them for private tuning: the runs and the
judge use our compute and our Anthropic key, and nothing is uploaded.

Do not upload results or register this image on the ReviewBench portal
without approval. The image contains Faire's review prompts and skills.

## How it works

ReviewBench starts one container per pull request, mounts the repository at
the head commit, and reads one findings file
([agent contract](https://github.com/review-bench/ReviewBench/blob/main/AGENT_CONTRACT.md)).

- `adapter.py` is the image entrypoint. It runs the orchestrator in SHA mode
  with `mode=local` (no pull request, no GitHub API, nothing posted) and
  converts `conflict/surviving_findings.json` to the findings file.
- `Dockerfile` and `build.sh` build the image from this checkout, with
  uncommitted changes, and a local `faire-agent` release folder.
- `run.sh` runs the image on the benchmark pull requests through
  ReviewBench's `scripts/try-agent.sh`. The container reaches only the
  hosts in `RB_EGRESS_ALLOW` (default `api.anthropic.com`), through
  `egress_proxy.py`. The pull requests and their
  review comments are public, so a reviewer with open network access could
  read the answers.
- Clients that ignore `HTTPS_PROXY` (Node's HTTP/2 client in the Cursor SDK
  bridge) reach the proxy through its TLS pass-through on port 443: the
  reviewer resolves the allowed hosts to the proxy, which checks the TLS
  server name against the allowlist.
- `docker-shim.sh` is the `docker` that `try-agent.sh` calls. Before each
  run it fetches every object of base and head, because `try-agent.sh` makes
  a partial clone and the proxy refuses the fetches git makes on demand.
- `judge.sh` scores the findings with the leaderboard's judge model,
  Claude Sonnet 5.

## Run it

You need Docker, git, jq, Node.js, `faire-agent` on `PATH`, and
`ANTHROPIC_API_KEY`.

```bash
git clone https://github.com/review-bench/ReviewBench ~/ReviewBench
```

```bash
(cd ~/ReviewBench && npm ci)
```

```bash
export REVIEWBENCH_DIR=~/ReviewBench
```

```bash
./build.sh
```

```bash
./run.sh ~/rb-runs/test-1 --workers 4
```

```bash
./judge.sh ~/rb-runs/test-1
```

For a profile that runs on Cursor (`client_type: cursor`, for example
shared-eng before `b896ee5`), also set `CURSOR_API_KEY` and allow the Cursor
hosts:

```bash
export RB_EGRESS_ALLOW=api.anthropic.com,api2.cursor.sh,api.cursor.com
```

To review with an older shared-eng commit, build the image from a worktree at
that commit with this folder copied in:

```bash
git worktree add --detach ../se-old <commit>
```

```bash
cp -r . ../se-old/faire-agentic-workflows/pr-ops/reviewbench
```

```bash
../se-old/faire-agentic-workflows/pr-ops/reviewbench/build.sh faire-review-reviewbench:<commit>
```

Then give `run.sh` the tag with `--image`.

`run.sh` runs the 25-PR test set by default. Use `--set full` for all 219
pull requests and `--pr <index>` for one. Run `run.sh` again with the same
folder to retry only the pull requests that failed. Use a new folder for each
configuration, so findings from different runs do not mix.

Each pull request writes `work/<index>/out/<key>/run.json` with its duration
and reviewer cost. A retry keeps the earlier attempt in
`work/<index>/failed-<n>/`. The summary at the end of `run.sh` gives the cost
of the last attempts and, separately, the cost of the failed attempts. A
failed attempt reports only the operations that finished, and one that was
stopped from outside reports no cost, so the failed-attempt cost is a lower
bound. `egress.log` lists every outbound request; a refused host other than
telemetry means that a reviewer tried to leave the sandbox.

## Run it in CI

Comment `/reviewbench` on a shared-eng PR to score its head on the 25-PR test
set, or `/reviewbench full` for the full set of 219 pull requests. A full-set
run costs about $210 and takes about 1.5 hours; a test-set run about $25. You
need write access, and the PR must come from this repo, not a fork. The
workflow
[`faire-review-reviewbench.yml`](../../../.github/workflows/faire-review-reviewbench.yml)
posts the report on the PR, beside the last baseline run of the same set, and
updates the same comment on each later run. The report is advisory: a few
points of change on 25 pull requests can be noise.

A baseline run is a run on `main`: the weekly test-set run (Monday), or a run
of the workflow by hand with `set` = `test` or `full`. A PR run is never a
baseline run. Until a full-set baseline run exists, a `/reviewbench full`
report has no comparison.

The workflow calls `ci.sh`, which does the whole run in one command: it clones
ReviewBench at a pinned commit, builds, reviews, judges, and writes
`report.md` with `compare.py`. `github.sh` holds the GitHub side of the
workflow: it checks who asked, installs `faire-agent`, fetches the baseline
and posts the report. After each scheduled or manual run on `main`,
`send_metrics.py` sends the scores and the cost to Datadog as
`faire_review.reviewbench.*` metrics, tagged with the set, commit and run id, for the
[timeline](https://faire.datadoghq.com/dashboard/apa-t7y-fsu). Run `ci.sh` locally the same way:

```bash
./ci.sh ~/rb-runs/ci-1 --baseline ~/rb-runs/test-1
```

## Save the results

Save the results as soon as `judge.sh` ends. A run folder on a session
runner does not outlive the session, and a full run costs about $210 to
repeat.

Create one new Notion page per run under
[ReviewBench](https://app.notion.com/p/faire/ReviewBench-4092efb5c25a80118fa2fd482599c990)
in Code Review Hub. Use the
[first full-set results](https://app.notion.com/p/4092efb5c25a816eb555c9a2f6049713)
page as the model. Put on the page:

- A title with the set, the date and what changed, for example
  "Full set, 2026-11-04: grader threshold 0.6".
- The setup: the shared-eng commit and image tag, the `faire-agent` version,
  the judge model, and any change from the last run.
- The totals from `scoring/results.json`: precision and recall (grounded and
  augmented, macro and micro), the outcome breakdown, and the results by
  severity and by category.
- The reviewer cost and the time, from the `run.json` files, and any pull
  request that failed or was retried.
- A table with one row per pull request: score, findings, cost and time.
- An inline database with one row per finding from
  `scoring/results.details.json`: pull request, file, lines, message, judge
  decision and matched golden finding.
- `scoring/results.json` and `scoring/results.details.json` as attachments,
  so the raw results stay with the page.

## Limits

- Offline scores are for tuning only. They are not leaderboard scores.
- The benchmark repositories are public open-source projects. Most Faire
  skills do not trigger on them, so the score measures the core pipeline
  (skill selection, `cursor_review`, the general review skills, dedup,
  grading and conflict resolution), not Faire Review on Faire code.
- The `github-remote`, `linear` and `montecarlo` MCP servers are not
  configured in the image.
- Claude's `WebSearch` and `WebFetch` tools can run on Anthropic's servers,
  where the proxy cannot see them. faire-agent enables them only for an
  operation with `web_enabled`, and the image also denies them in Claude
  Code's managed settings, which no other setting overrides.
- Cursor's `WebSearch` and `WebFetch` tools can run on Cursor's servers,
  outside the sandbox. After a Cursor run, find the pull requests that used
  them with `grep -l '🔧 web' logs/*.log`, and score them separately.
- `try-agent.sh` does not enforce ReviewBench's 30-minute limit per pull
  request. Check `duration_s` in each `run.json`.
