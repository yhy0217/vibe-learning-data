---
name: agentic-testing-build-web
description: Checks once that the web apps a change affects start at the pinned SHA, before any Execute spends its budget. Use when the agentic testing pipeline runs its Build stage on web.
metadata:
  id: 2f7c5423-d32c-4788-828c-d1c4d6870810
  version: 5
  product_area: AI_TOOLS
user-invocable: false
---

# Agentic Testing Build (web)

`<AT>` is the `agentic-testing` directory this skill sits in. One Build child covers every app, so there is no `app`.

It starts only the apps Nx reports affected, and none when none are.

## Gate

Require `run_id` and `run_context_uri`, then follow handoff.md's Checkout in
the frontend repository:

```bash
export RUN_ID="<supplied run_id>"
RUN_JSON="$(python3 <AT>/scripts/setup_run.py fetch --locator "<supplied run_context_uri>")"
ROOT="$(jq -r .workspace_root "$RUN_JSON")"
```

## Build

From `$ROOT/frontend`, run this with the values from `run.json`, and return its JSON as is.

```bash
python3 "$ROOT/shared-eng/agentic-testing/scripts/build_web.py" "$(jq -r .source_sha "$RUN_JSON")" --log "$(dirname "$RUN_JSON")/build.log" --timeout 1200
```

If it is `blocked`, or the log shows no progress for several minutes, stop it and read its output and the log. Most failures are intermittent local setup problems. Fix what you can without changing the PR's code or dependencies, such as a leftover process or a broken install, then, if less than 30 minutes have passed since you started, run it once more and return that result. If the log points at a change in the PR, say so with the lines that show it.
