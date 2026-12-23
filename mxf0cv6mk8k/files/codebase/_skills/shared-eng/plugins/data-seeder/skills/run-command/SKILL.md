---
name: run-command
description: >
  Internal skill that executes a data-seeding request: temporary `faire create data` or
  repo-backed `./run_script`. Handles auth, retries, credential extraction, and error
  categorization. Called only by `data-seeding`. Do not use this as a user-facing entry point.
user-invocable: false
metadata:
  id: 56fb11b4-b802-4ecf-a31b-155ffb25f792
  version: 10
  product_area: e2e_infrastructure
---

# Run Command Skill

## Role

Execute already-generated templates against a Faire environment and return structured results.
This is `/data-seeding` Step 4. It does not parse requests, generate templates, or open PRs.

Read these before running anything:

- `../data-seeding/references/auth.md`
- `../data-seeding/references/run-script.md`
- `../data-seeding/references/token-alias.md`
- `references/error-types-and-examples.md`

If any of those files is unreadable, return `success: false` with `type: logic_error` and
`message: "Required reference file <path> not found — cannot proceed safely."`

When invoked by `data-seeding`, execution is not optional: run the command, retry/fix across 3
command executions total, and return command evidence.

## Input

```json
{
  "mode": "temporary | repo-backed",
  "environment": "prerelease",
  "url": "https://www.prerelease.faire.com",
  "template_path": "/tmp/data-seeder/[slug]/data_template.json",
  "output_env": "/tmp/data-seeder/[slug]/.env",
  "request_folder": "data/[location]/[use-case]/[name]"
}
```

Temporary: `template_path` + `output_env`. Repo-backed: `request_folder`.

## Output (success)

```json
{
  "success": true,
  "output": "full stdout/stderr",
  "run_script_command": "./run_script prerelease data/common/e2e/seed_artisan_candles https://www.prerelease.faire.com",
  "run_script_exit_code": 0,
  "env_file": "/tmp/data-seeder/[slug]/.env",
  "credentials": {
    "brands": [
      {
        "name": "Artisan Candles",
        "token": "br_abc123",
        "email": "...",
        "password": "..."
      }
    ],
    "retailers": [
      {
        "name": "The Gift Shop",
        "token": "rt_xyz789",
        "email": "...",
        "password": "..."
      }
    ],
    "products": [{ "id": "prod_001", "name": "Lavender Candle" }]
  },
  "errors": []
}
```

For temporary runs, `run_script_command` is the exact `faire create data ...` command.

## Output (failure)

```json
{
  "success": false,
  "output": "full stdout/stderr",
  "run_script_command": "...",
  "run_script_exit_code": 1,
  "env_file": null,
  "errors": [
    {
      "type": "syntax_error",
      "message": "...",
      "fixable": true,
      "suggestion": "..."
    }
  ],
  "credentials": null
}
```

## Execution

0. If `request_folder` ends in `.sh`, strip the filename and use the parent directory.
1. Apply **auth.md**. Log `📍 CHECKPOINT: Starting Step 4` immediately before the command.
2. Run the command from **run-script.md** for the requested mode. Show the exact command, then
   execute. Only pause if multiple folders match the `request_folder` glob. Dry-run is not a
   supported input; ignore dry-run language in the upstream request.
3. Capture command, exit code, stdout/stderr, and `.env` path.
4. Attempt budget: 3 command executions total (initial run = attempt 1; each fix or wait-retry
   is the next attempt). Stop and return `success: false` after the third execution exits
   non-zero. Never execute a fourth time.
   On failure, classify with **error-types-and-examples.md** and **token-alias.md**:
   - Fixable → edit the file, re-run the same command (counts as the next attempt)
   - Retryable → wait (durations in error-types-and-examples.md), re-run unchanged
   - Report → return `success: false` with the blocker
5. `success: true` only when the final command exits 0 **and** `.env` has parseable credentials.
   Parse keys matching `<LABEL>_<N>_TOKEN`, `<LABEL>_<N>_EMAIL`, `<LABEL>_<N>_PASSWORD`,
   `<LABEL>_<N>_NAME`, and for products `PRODUCT_<N>_ID` / `PRODUCT_<N>_NAME`. `LABEL` is the
   entity label (`BRAND`, `RETAILER`, `PRIMARY_RETAILER`, …). Group by index `N`. If `.env` is
   missing or has no credential keys, return `success: false` with a `logic_error`. Log
   `✅ CHECKPOINT: Step 4 Complete` only on `success: true`.

Do not commit, push, or open a PR. Return evidence to `/data-seeding`.
