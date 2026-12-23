---
name: data-seeding
description: >
  Main entry point for all test data needs in Faire environments (prerelease, new-staging, sandbox).
  Use this skill for any of the following:

  Creating fresh test data — "I need a US retailer with NET60", "seed 2 brands with products for e2e",
  "create an order between a brand and retailer", "place 3 DELIVERED orders between r_X and b_Y",
  "seed a damaged-missing issue report on bo_Z", "seed a flash sale", "create flash sale test data".

  Copying an existing entity from staging — "copy b_89cb3vlj with Flash sales product area inspire",
  "copy retailer r_cycezbcjfb include orders and messages", "replicate brand b_abc123 to prerelease".
  Copy requests are detected by the b_ or r_ token prefix and routed through the copy-entity
  sub-skill for the base copy, then this skill resumes for any requested extra data.

  When in doubt, use this skill — it will figure out whether to create fresh data or copy from staging.
user-invocable: true
metadata:
  id: 53f4a2dd-e621-4d9a-91ee-e308aa52659c
  version: 34
  product_area: e2e_infrastructure
---

# Data Seeding Skill

## Role

Orchestrate the complete data seeding workflow. Delegate to specialized skills for template generation and execution, but own the end-to-end contract.

Every run starts with the required, non-blocking capability check in Step 0. It files Linear follow-up tickets so missing seeding capabilities get built over time. Running it is mandatory; only its outcome is non-blocking, so it never decides whether the request proceeds. Skipping Step 0, or omitting the `Capability follow-up:` line from the Step 6 report, is a failure of this workflow even when the data was created successfully — see **Step 0** below.

Step 4 (script execution) is mandatory — without it no test data is created and no credentials exist. A workflow/Samurai invocation is incomplete until a local execution command has run, failed with an explicit non-fixable blocker, or exhausted the fix/retry loop below.

## Automation Execution Contract

When called by Samurai or another workflow, you must complete every step below — including the
Step 0 capability check and Step 4 execution — before returning. Do not stop after file
generation. Return structured execution evidence (`execution_success`, command, exit code, logs,
created files, accounts, `capability_follow_up`).
Fix/retry up to 3 total attempts on fixable errors. The 6-Step Workflow is the single source of
truth; do not treat this paragraph as a separate procedure.

## Persistence Model

The two paths are fundamentally different — choose the right one before generating anything:

- **Non-persistent data** (default): run `faire create data` directly in the current session. No script file is needed; just run the CLI command with the template and capture credentials. Files may be written under `./tmp/data-seeder/[slug]/` for reference but are not committed.
- **Repo-backed data**: generate files under the data-seeder checkout using the `create_data_from_template` script format and execute with `./run_script`. Use this when the user asks to persist, commit, merge, keep, survive rebuilds, or open a PR, **or** when the caller passes `target_directory` under `data/`.

Repo-backed execution is independent of who opens the PR. See **Delivery wrappers and `create_pr`** below.

For repo-backed data when `create_pr` is true (this skill owns the PR):

1. Locate or clone the data-seeder checkout (see `references/repository-preflight.md`).
2. Create a branch in that checkout.
3. Write all files (`data_template.json`, templates, `.sh` script) under `data/[location]/[use-case]/[name]/` using the `create_data_from_template` script format.
4. From the data-seeder repo root, execute the generated folder with `./run_script [environment] [subfolder] [url]` and require exit code 0.
5. If `./run_script` fails with a fixable/retryable error, edit the files or wait as appropriate and re-run the same folder up to 3 total attempts.
6. Only after that successful `./run_script` run, commit, push, and open a PR in the data-seeder repo — not in the current repo.
7. Apply the `run-ci` label to the created PR, then continue to credential extraction and reporting. Do not stop after PR creation.

When `create_pr` is false, do steps 1, 3, 4, and 5 only (no branch, commit, push, or PR). Return `created_files` and credentials so the caller can open the PR.

## Delivery wrappers and `create_pr`

This skill is the only generate/execute engine. Channel-specific delivery lives elsewhere.
Do **not** re-run `data-seeder-capability-check` from a wrapper — Step 0 is the only
capability check. Wrappers must invoke this skill (and therefore Step 0) before Slack,
preview, or PR, and must not skip Step 0.

| Caller                                | How data is created                                           | Who opens the PR                                                         |
| ------------------------------------- | ------------------------------------------------------------- | ------------------------------------------------------------------------ |
| Local `/data-seeding`                 | Temporary `faire create data` unless the user asks to persist | This skill, only when the run is repo-backed (`create_pr` defaults true) |
| `data_seeding_intake_v2`              | Always repo-backed under the caller's `target_directory`      | The intake agent. Pass `create_pr: false`.                               |
| `agentic-testing-data-seeding-intake` | Temporary only                                                | Nobody. Pass `create_pr: false`.                                         |

### `create_pr`

- Interpret a missing `create_pr` as `true` when the run is repo-backed, otherwise `false`.
- A run is **repo-backed** when any of these is true: `persistence: permanent`, the user asked for a PR, or the caller passed `target_directory` under `data/`.
- **`create_pr: false`:** generate files, run `./run_script`, return credentials and `created_files`. Do not create a branch, commit, push, or open a PR. The caller (intake) may still open a PR from those files even if `./run_script` failed.
- **`create_pr: true`:** the persistent PR flow above — `git commit` / `git push` / `gh pr create` / `run-ci` only if `./run_script` exits 0.
- Temporary local runs (no `data/` target) ignore `create_pr`; they never open a PR.

When a wrapper passes `target_directory: data/<env>/...`, use repo-backed `./run_script`
even if its `persistence` value is `temporary`. Intake uses that flag for auto-close
labels, not for execution mode. If the caller also passed `use_case` and `target_directory`,
use them as-is; do not re-infer the location.

## Repository Preflight

Before writing files, executing scripts, or creating PRs, confirm that you are in a valid data-seeder checkout. Read `references/repository-preflight.md` for the repo detection and missing-repo decision tree.

If the user only wants to plan or review proposed data, do not require the repo yet. Use S3 schema discovery, present the data shape, and wait for approval.

## Single setup wrapper

Run the setup wrapper in this skill's folder (the folder that holds this `SKILL.md`) once before generating templates. It chooses local-only or persistent mode, creates the local working directory when needed, fetches the Faire CLI S3 capabilities cache once, and tells downstream steps which script format to generate.

```bash
"[data-seeding skill folder]/scripts/setup-data-seeder-workspace.sh" \
  --mode local \
  --slug "[request-slug]"
```

Use `--mode local` for normal temporary requests. It writes under `./tmp/data-seeder/[request-slug]/` in the current repo and never creates a PR.

Use `--mode persistent` when the run is repo-backed (user asked to persist/PR, or the caller passed `target_directory` under `data/`). It requires a real data-seeder checkout; if none exists, the wrapper clones `Faire/data-seeder` as a sibling of the current repo and returns that checkout as `DATA_SEEDER_REPO_ROOT`. If clone fails, follow `references/repository-preflight.md` and report the exact Git/auth blocker. `--mode persistent` does not imply this skill should open a PR; honor `create_pr`.

Read the wrapper's `KEY=VALUE` output and reuse it:

- `DATA_SEEDER_WORK_DIR` — base directory for generated files
- `DATA_SEEDER_REPO_ROOT` — data-seeder checkout root when available
- `FAIRE_CLI_CAPABILITIES` — canonical capabilities JSON path
- `DATA_SEEDER_CAN_PERSIST` — whether persistent mode is possible without cloning
- `DATA_SEEDER_SCRIPT_FORMAT` — `direct_faire_create_data` for local mode, `create_data_from_template` for persistent mode
- `DATA_SEEDER_AUTH_MODE` — `cloud` for CI or E2E secret environments; otherwise `local`
- `DATA_SEEDER_CAPABILITIES_STATUS` — `available`, `missing`, or `skipped`
- `DATA_SEEDER_CLONED` — `true` when the wrapper cloned a missing data-seeder checkout

Do not separately ask whether the user wants "local only" vs "persist" when the prompt already says `temp`, `temporary`, `persist`, `PR`, or equivalent.

## Shell

Follow `references/run-script.md` for every shell command, including template preparation.

## Auth

Read `references/auth.md` in full and apply it before any `faire`, S3, or `./run_script` call.
Do not restate those rules inline. Cloud runs should always try execution with the provided
secrets instead of surfacing generic auth hints. When the setup wrapper cannot fetch
capabilities in cloud mode (`DATA_SEEDER_CAPABILITIES_STATUS=missing`), use frontend-source or
CLI-help fallback; do not run SSO and do not fall back to repeated per-file S3 fetches.

## Defaults and S3 cache

Default the target environment to `prerelease` when the user does not specify one. Use `https://www.prerelease.faire.com` as the default URL for prerelease runs.

Default the use case to `e2e` when the user does not specify one. If the user names an environment and a use case that normally map to different data directories, the explicit environment wins. For example, `prerelease, admin, temp` means `data/prerelease/admin/`; do not ask the user to choose between sandbox and prerelease.

Default persistence to non-persistent/temporary unless the user says the data should persist, be permanent, survive rebuilds, or be opened as a PR. Temporary data should still be executed when the user asks to seed real data; it just should not be committed or PR'd.

Create required supporting entities by default. For example, if the user asks for orders and does not provide an existing retailer, create a retailer automatically; do not ask whether to create one. Only ask for a supporting entity when the user explicitly says to use an existing entity but omits the token/email.

### Orders and issue reports

Read `references/seeding-orders-and-issue-reports.md` for the full guide (discovery source: [Faire/frontend#58590](https://github.com/Faire/frontend/issues/58590)).

**Standard order states** (`NEW`, `BRAND_CONTACTED`, `PROCESSING`, `SHIPPED`, `DELIVERED`, `CANCELED`): set `orderState` via `faire create order` or V2 `orders[]` in `data_template.json`. `faire create order --brandTokens` is honored on current CLI builds — use it for brand-pinned orders.

**Issue-report states** (`DAMAGED`, `MISSING`, `NEVER_ARRIVED`): create the order in `DELIVERED`, then POST `/api/brand-order-issue-reports/{brand_order_token}/issue-reports` using the body in `references/seeding-orders-and-issue-reports.md`. Item tokens come from `GET /api/brand-order/{brand_order_token}` → `orders[].items[].token`. `"action": "REPLACE"` returns `replacement_brand_order_token`.

**Do not use `faire orders`** (singular, not `faire create order`) for brand-pinned seeding — it ignores `--brandTokens` and samples brands randomly.

**Escalate to admin2 UI** for clawback/payout states that have no CLI/API write path: `clawback_due_at` initialization (brand-accept requires brand auth; admin PATCH only updates existing non-null values), `clawback_payment`, `payout_due_at` overrides, and nulling `total_amount` on an existing issue report. There is no `issueReports[]` in `dataTemplateV2.json` — issue reports are always a post-step after order creation.

### Flash sales

Read `references/seed-flashsales.md` for the full guide.

Use the capabilities JSON from the setup wrapper run in Step 1 — do not re-fetch S3. If
capabilities are missing in local mode, follow the SSO retry path in the Auth section.

If the user approves the data and wants it persisted, move into repo-backed mode:

1. Run the setup wrapper in persistent mode; it checks the current repo, the current git root, and the sibling `../data-seeder`.
2. If no checkout exists, let the wrapper clone the data-seeder repo as a sibling of the current repo, usually `../data-seeder`.
3. Create the files in `DATA_SEEDER_REPO_ROOT`, run the generated folder through that checkout's repo-root `./run_script`, then commit, push, and create the PR from that repo only if `./run_script` exits 0.

If clone, push, or PR creation fails because of missing Git access, stop and return the generated draft files or patch plus the exact blocker. Do not create `data/common/`, `data/prerelease/`, or `data/sandbox/` in an unrelated repository. If `create_pr` is false, a Git push failure is not a blocker — return the generated files.

For persistent data, never commit generated `.xlsx` catalog files. Brand copy workflows upload the
catalog to S3 and store the `s3Key` in `data_template.json`; the local spreadsheet is only a
temporary extraction artifact.

In a data-seeder checkout, ensure the repo root `.gitignore` contains `data/**/*.xlsx` before
staging persistent copy files. This covers generated catalog paths such as
`data/prerelease/insider/flashsale/templates/brand/flashsale-brand.xlsx`.

## Copy Requests - Base Copy First, Then Resume

Treat copy requests as a two-phase workflow:

1. Use `copy-entity` to copy only the base brand or retailer config and the CLI-generated minimal
   `data_template.json`. The helper must remove copied brand/retailer image fields and normalize
   `data_template.json` to top-level `"version": 2` before returning.
2. Resume this `data-seeding` skill for everything else: orders, conversations, messages, extra
   products, supporting brands/retailers, execution, error recovery, and persistent PR flow.

If the request contains a `b_...` or `r_...` token, or copy/cp/replicate/migrate verbs for a
brand or retailer, call `copy-entity` after preflight and setup. Split **base copy** (type,
token, **source environment** default staging, seed/target environment, persistence mode,
slug/product area — default `intake/<requester-username>`) from **extra data**. Do not pass the
run's default prerelease env as `sourceEnv`. No extras → Step 4 with the generated
`data_template.json`. Extras → keep that brand/retailer row, catalog `s3Key`, top-level
`"version": 2`, and `copy-entity` image cleanup; do not re-add copied image/logo/photo/
thumbnail/cover/hero/banner fields; exclude local `.xlsx`; then continue Steps 2–6
(`build-data-template` / generation skills) to add the extras.

---

## 6-Step Workflow

### Step 0: Capability Check (required on every request, never blocking)

**Required.** Read and run `data-seeder-capability-check` on **every** request before parsing
requirements — fresh creates, copy requests, workflow/Samurai invocations, intake wrappers, and
enrichment alike. It statically inspects `Faire/frontend` and the data-seeder repo, then files
Warp-delegated Linear tickets (EPDD Foundations / Data Seeder) for any capability the tooling is missing. Reading its front
matter is not running it; execute its workflow.

This is the only capability check. Delivery wrappers such as `data_seeding_intake_v2` must not
invoke `data-seeder-capability-check` themselves and must not skip this step.

"Non-blocking" means the check's **outcome** never stops seeding. It does not mean the check is
optional. Skipping Step 0 — including because the request looks simple, a workaround is already
known, or the outcome "can't block anyway" — is a failure of this workflow, as is omitting the
`Capability follow-up:` line from the Step 6 report.

The check is a self-improvement step, not a gate. The user's data is the primary deliverable, and
the follow-up report is a required secondary deliverable. Specifically:

- **Never block on it.** A capability gap, a missing frontend checkout, an unauthenticated Linear
  MCP, or a failed `save_issue` all leave the request unchanged — continue to Step 1.
- **Never ask the user to fix it first.** Do not pause for Linear auth, plugin installation, or a
  team choice. They can sort that out after they have their data.
- **Never let it slow the run down.** Do not clone a large repo just to sharpen a gap
  description, and do not retry ticket creation more than once. Keep the check cheap; do not
  skip it.
- **Never hide a failure.** If a ticket could not be created, say so as soon as it happens and
  again in the Step 6 report.

When the check reports a gap, treat it as context, not a verdict. Several known gaps already have
documented workarounds in this skill — issue reports via `faire api call`, admin2-only clawback
states — so continue and let Steps 1–6 determine what can actually be created. Only tell the user
something is impossible when execution proves it, not because the capability check flagged it.

Carry the check's outcome into the Step 6 report as a mandatory `Capability follow-up:` line
(and `capability_follow_up` in structured output), using exactly one of these forms. Use the
"handoff incomplete" form whenever a filed ticket's `"error"` says Warp was not delegated:

```text
Capability follow-up: <Linear URL> (EPDD Foundations / Data Seeder, Warp delegated)
Capability follow-up: <Linear URL> (handoff incomplete — <ticket error>). Needs Warp delegated.
Capability follow-up: not filed — <reason>. Tracking only; seeding continued.
Capability follow-up: none needed — all required capabilities present.
```

If the capability check itself errors out in a way not covered above, note the error, skip the
rest of Step 0, and continue to Step 1. Report it as
`Capability follow-up: not filed — capability check errored: <error>`.

### Step 1: Parse Requirements

Read `references/request-rewrite-cache.md` first (including when the prompt is already structured). If a case fits the request's intent (per that file's rules), require its **Set** values and drop conflicting taxonomy/image choices. Otherwise change nothing.

If the prompt contains structured data with environment, entities, and quantities already specified, skip to Step 2.

Extract these from the prompt and apply defaults:

- Entities (brands, retailers, products, orders, etc.) and quantities
- Environment (defaults to prerelease unless the user says sandbox or staging)
- Use case (defaults to e2e unless the user says admin, android, pos, or another specific feature)
- Locale, payment terms, and other specifics
- Persistence (defaults to temporary/non-persistent). Treat the run as repo-backed when
  `persistence: permanent`, `target_directory: data/<env>/...`, `create_pr` is passed, or the
  request asks for a PR. Intake's `persistence: temporary` still means repo-backed execution when
  a `data/` target directory is provided; that flag is for auto-close labeling in the wrapper.
- Persist end date — if the user asks to persist **for** a duration or **until** a date, record
  `persist_end_date` as inclusive `YYYY-MM-DD` (relative durations computed from the run date).
  When they later ask to mark created tokens with `faire data-seeder persist`, pass that value as
  `--endDate` via `persist-data-seeder`. If persistence is requested without a duration, leave the
  end date unset (CLI default: 4 weeks).
- Order state — if the requested state is outside `NEW` | `BRAND_CONTACTED` | `PROCESSING` | `SHIPPED` | `DELIVERED` | `CANCELED`, plan a two-step flow: create the order in `DELIVERED`, then POST an issue report (see **Orders and issue reports** above). If the request involves clawback payment, payout overrides, or null `total_amount`, tell the user upfront that admin2 UI is required.

If user requests `createProductsForAllCategories`: warn that it creates 100+ products and is very slow, then confirm before proceeding.

Before creating or adding products, resolve the parent brand country/currency. Product prices are interpreted in the brand's shop currency; product templates usually do not contain an explicit currency. For copied brands, read the generated brand template before adding products or US/domestic order assumptions. If products or orders need USD/domestic US behavior, make the brand template USA/USD consistently (`user.locale_key.country`, `info.based_in_country`, minimum amount currencies, and `shopCurrency`) rather than leaving a CAN/EU copied brand with USD product creation.

Do not ask follow-up questions for fields that can be defaulted or inferred. Ask only when missing information would result in creating different types or quantities of entities than requested, such as:

- Existing entity requested but token/email omitted
- Multiple mutually exclusive interpretations with no explicit environment or use case
- Persistent data requested but data-seeder clone/fetch fails because Git access is unavailable
- A dangerous or unusually large request, such as `createProductsForAllCategories`

After parsing, immediately run the setup wrapper with `--mode local` or `--mode persistent` based on whether the run is repo-backed. Use `DATA_SEEDER_WORK_DIR` as the root for generated files.

For non-persistent requests, `--mode local` is sufficient — the wrapper only needs to fetch CLI capabilities and create the tmp directory. No `.sh` script will be committed or PR'd, but Step 4 must still execute the data locally before reporting success.

### Step 2: Show What Will Be Created

1. If the caller passed `target_directory` under `data/`, use it and skip `infer-data-location`.
   Otherwise call `infer-data-location` → get target directory, unless the environment/use case
   already unambiguously determines it
2. Optionally call `discover-faire-data-capabilities` → get schema info
3. Apply `references/token-alias.md` to every candidate alias (sanitize, uniqueness grep).

4. Present what will be created in one concise progress update: brand names, tokenAliases, retailer names, payment terms, product counts, directory location

Proceed directly to generation after the progress update unless the user has asked to review before execution, the request is persistent, or Step 1 found multiple valid interpretations of the requirements that would result in substantially different data. Do not ask "does this look right?" for ordinary temporary data.

### Step 3: Generate Templates and Scripts

Generate templates under `DATA_SEEDER_WORK_DIR`:

1. Call `generate-data-seeding-templates` → creates brand/retailer/product template JSON files and returns paths.
2. Call `build-data-template` to assemble `data_template.json` with top-level `"version": 2`.
3. **For repo-backed mode only:** call `generate-shell-script` with `DATA_SEEDER_SCRIPT_FORMAT=create_data_from_template`. The script must follow the data-seeder repo convention — source `utils/create_data_from_template.sh` from the repo root and call `create_data_from_template`. Place files under `data/[location]/[use-case]/[name]/` in the data-seeder checkout (or the caller's `target_directory` when provided).

**For non-persistent mode:** no `.sh` script is needed — Step 4 runs the `faire create data` CLI directly.

Every persistent script must export:

```bash
export TARGET_ENVIRONMENT
export URL
export DEFAULT_ENV=$TARGET_ENVIRONMENT
export IS_E2E_TEST=true
export IS_DATA_SEEDER=true
export SANDBOX_URL=$URL
export FAIRE_CLI_CAPABILITIES="${FAIRE_CLI_CAPABILITIES:-/tmp/faire-cli/faire-cli-capabilities.json}"
```

Do not use `yarn faire` or the obsolete standalone `faire create_data_from_template` command in either mode. Do not commit files here and do not return to the caller here — proceed directly to Step 4.

### Step 4: Execute Data Creation

Delegate execution to `run-command`. Read `references/run-script.md` for the command contract.
Tell the user you are running data creation first. `run-command` logs the Step 4 checkpoints.

Pass `mode: temporary` with the template path for local runs, or `mode: repo-backed` with the
request folder when `target_directory` is under `data/`. Workflow/Samurai calls must not skip
this step. Do not run `./run_script` or `faire create data` from this skill — `run-command` owns
the command.

After `run-command` returns, tell the user immediately whether it succeeded or failed. On
failure, continue to Step 5. On success, continue to the issue-report post-step if needed, then
the `create_pr` block below.

**Issue-report post-step:** When Step 1 identified DAMAGED/MISSING/NEVER_ARRIVED (or REPLACE) requirements, run the issue-report POST after orders exist. Use `GET /api/brand-order/{brand_order_token}` for item tokens, then `faire api call -x POST /api/brand-order-issue-reports/{brand_order_token}/issue-reports` with the body schema in `references/seeding-orders-and-issue-reports.md`. Include created issue-report and replacement-order tokens in Step 6.

**For repo-backed mode, after a successful `./run_script` execution:** if `create_pr` is false,
skip commit, push, and PR creation. Return `created_files`, credentials, and
`capability_follow_up` so the caller can open the PR.

If `create_pr` is true, commit all files, push, open a PR in the data-seeder repo, and apply the
`run-ci` label:

```bash
cd [data-seeder-checkout]
# The previous ./run_script [environment] data/[location]/[use-case]/[name] [url]
# command must have exited 0 before continuing.
touch .gitignore
if ! grep -qF 'data/**/*.xlsx' .gitignore; then
  printf '\n# Generated brand copy catalogs are uploaded to S3.\ndata/**/*.xlsx\n' >> .gitignore
  git add .gitignore
fi
git add 'data/[location]/[use-case]/[name]/**/*.json' 'data/[location]/[use-case]/[name]/*.sh'
git commit -m "[description of what data this creates]"
git push -u origin [branch-name]
PR_URL=$(gh pr create --title "[title]" --body "[description]")
gh pr edit "$PR_URL" --add-label run-ci
```

If the `run-ci` label does not exist, `gh label create run-ci --description "Run CI for this pull request" --color "0E8A16"` once, then retry. Keep the PR URL for Step 6. Do **not** return immediately after opening the PR; workflow/Samurai callers still need the created credentials in the thread reply.

Do not commit, push, or create a PR if `create_pr` is false, if the repo-backed validation was
not performed by `./run_script` from the data-seeder repo root, or if that command exited
non-zero.

Before committing, run `git status --short data/[location]/[use-case]/[name]/` and confirm no
`.xlsx` files are staged or tracked. If a generated spreadsheet appears, fix the `.gitignore`
pattern, unstage it, or delete it from the working tree; the PR should contain JSON templates,
scripts, and the `.gitignore` update only when that ignore rule was missing.

### Step 5: Handle Errors

`run-command` already loops on fixable and retryable errors (see
`references/run-script.md` and `run-command/references/error-types-and-examples.md`). If it
returns `success: false` after exhausting attempts, report the blocker and do not open a PR.

**If success:** extract credentials from the returned `.env` path and proceed to Step 6.

### Step 6: Report Results

Read the `.env` file from `/tmp/data-seeder/[output-dir]/.env` and extract all tokens, emails, and passwords.

```text
Data seeding complete!

Brand:    [name]
  Email:    [BRAND_1_EMAIL]
  Password: [BRAND_1_PASSWORD]
  Token:    [BRAND_1_TOKEN]

Retailer: [name]
  Email:    [RETAILER_1_EMAIL]
  Password: [RETAILER_1_PASSWORD]
  Token:    [RETAILER_1_TOKEN]

Products: [N] created
  [Product name 1]
  [Product name 2]

Files created:
  [list of template files]
  .env: [path]

Environment: [environment]
Capability follow-up: [REQUIRED — Linear URL | not filed — reason | none needed]
```

If orders or conversations were created, include them in the summary too.

For repo-backed data when this skill opened the PR (`create_pr: true`), include the PR URL and
explicitly state that the `run-ci` label was applied. When `create_pr: false`, omit a PR URL;
the caller owns delivery.

The `Capability follow-up` line is required in every report, including failed runs. A report
without it means the workflow was not followed (this is separate from `execution_success`). When Step 0 could not create the
ticket, state what was attempted, why it failed, and that seeding continued anyway — for example
`not filed — Linear MCP returned 401 (needs authentication). Tracking only; seeding continued.`
Do not drop the line, and do not let a missing ticket read as a partial failure of the seeding
request. Seeding success and capability-ticket success are reported independently.

### Samurai and workflow thread reply contract

When called by Samurai or any workflow with an originating Slack/GitHub/dev-portal thread, the final response must be a user-facing thread reply that includes:

- execution status and the exact command that succeeded or failed
- created account credentials (emails, passwords, and tokens) when `.env` exists
- PR URL and `run-ci` label status for repo-backed requests this skill opened (`create_pr: true`)
- the Step 0 capability follow-up line, including an explicit note when the ticket could not be
  created and the run continued without it
- any blocker if credentials could not be created

Do not rely on structured YAML, logs, or PR descriptions as the only place credentials appear. Users depend on the originating thread reply for access details, so a successful workflow is incomplete until the final answer contains the credential block. If the environment provides a thread-reply tool, post this final message there; otherwise make this credential block the final assistant response so the caller can relay it.

**Structured output for automation (always include when called by a workflow):**

```yaml
test_accounts:
  brands:
    - name: "Brand Name"
      email: "brand@example.com"
  retailers:
    - name: "Retailer Name"
      email: "retailer@example.com"
  products:
    - name: "Product Name"
execution_success: true
create_pr: true
pr_url: "https://github.com/Faire/data-seeder/pull/... or null when create_pr is false"
run_script_command: "./run_script prerelease data/[location]/[use-case]/[name]"
run_script_exit_code: 0
execution_logs: "[stdout/stderr from the final local execution attempt]"
created_files:
  - "data/[location]/[use-case]/[name]/data_template.json"
capability_follow_up:
  status: "created | not_filed | none_needed"
  url: "https://linear.app/... or null"
  error: "null, or why the ticket could not be created"
```

If execution ultimately fails, still return the same structured fields with `execution_success: false`, the final command, final non-zero exit code, final logs, and the specific blocker. This lets intake workflows decide whether to re-invoke the fix path or notify the requester.

`capability_follow_up` is independent of `execution_success`. A `not_filed` follow-up never makes
`execution_success` false, and a successfully filed ticket never makes a failed run look
successful.

## Delegation Map

| Task                             | Skill                                                                                    |
| -------------------------------- | ---------------------------------------------------------------------------------------- |
| Capability check (Step 0)        | `data-seeder-capability-check` (required on every request, non-blocking outcome)         |
| Parse natural-language input     | `parse-request` (optional)                                                               |
| Persist created token            | `persist-data-seeder` (optional `--endDate` when `persist_end_date` is set)              |
| Determine output directory       | `infer-data-location`                                                                    |
| Fetch CLI schema                 | `discover-faire-data-capabilities` (optional)                                            |
| Generate entity templates        | `generate-data-seeding-templates`                                                        |
| Assemble `data_template.json`    | `build-data-template`                                                                    |
| Generate shell script            | `generate-shell-script`                                                                  |
| Execute (Step 4)                 | `run-command`                                                                            |
| Copy `b_` / `r_` entities        | `copy-entity`, then resume this skill                                                    |
| PR creation (`create_pr: true`)  | `git commit` + `git push` + `gh pr create` + `run-ci` label after `run-command` succeeds |
| PR creation (`create_pr: false`) | Caller (for example `data_seeding_intake_v2`); this skill returns `created_files` only   |

Do not hardcode schemas or invent directory locations. Template JSON files are generated via
`generate-data-seeding-templates`; `data_template.json` via `build-data-template`; execution via
`run-command`. Commits and PRs are owned by this skill only when `create_pr` is true.

## Error Handling Summary

| Error type                                     | Action                                                                   |
| ---------------------------------------------- | ------------------------------------------------------------------------ |
| JSON/bash syntax                               | Fix and re-run                                                           |
| Duplicate tokenAlias                           | New unique alias, re-run                                                 |
| Invalid tokenAlias format (backend `link` 400) | Sanitize via `scripts/sanitize-token-alias.sh`, rewrite template, re-run |
| Invalid enum value                             | Fix to valid option, re-run                                              |
| Timing/propagation                             | Wait, re-run unchanged                                                   |
| Auth failure                                   | Local: SSO confirm only, then retry; cloud: missing/invalid E2E secrets  |
| Backend validation                             | Report to user                                                           |
| Step 0 capability gap found                    | Report it, continue seeding, try the documented workaround               |
| Step 0 Linear ticket not created               | Report what failed and why, continue seeding from Step 1 unchanged       |
