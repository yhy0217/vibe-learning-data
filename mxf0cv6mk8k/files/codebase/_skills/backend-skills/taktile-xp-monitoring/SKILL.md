---
name: taktile-xp-monitoring
description: Makes sure a Taktile XP is monitored before it goes live (layer 8 of the taktile-xp-build stack, or on its own). For an XP on the shared limit-increase pipeline it confirms the XP is covered by the existing log-based monitors; for anything else it makes sure the new pipeline logs its failures in a monitorable shape and adds Terraform log monitors in the platform-configs repo under the fintech-and-ops pod, as a PR with the doc's Eng reviewer requested. Run only when a human names it, or when taktile-xp-build invokes it.
disable-model-invocation: true
metadata:
  id: a39f85ba-e464-494e-8766-8f5ec5f76071
  version: 6
  product_area: NET_TERMS
---

# Monitor a Taktile XP

Read `backend/backend-net-terms/.agents/skills/taktile-xps/references/monitoring.md` first: which
log lines the limit-increase pipeline writes, which monitors watch them, and what they don't cover.

## Constraints

Manual invocation only. Run this skill when a human names it, or when `taktile-xp-build` invokes it
for layer 8.

MUST NOT apply Terraform, run `tofu apply`, or create monitors in the Datadog UI. Monitors change
only through a reviewed `platform-configs` PR; Spacelift applies it after merge.

MUST NOT change an existing monitor's query, threshold or recipients for other XPs. Add new
resources; edit a shared monitor only when the approved doc's Rollout & monitoring **Proposed
approach** says so.

MUST NOT change the text of a log line an existing monitor matches on. Monitors match exact
strings, so rewording one silently disables its alert.

MUST NOT add metrics, or a recurring backend task, to make something monitorable. Monitors here
read logs. Stuck-PENDING decisions are caught by a datascience SQL validator over Snowflake, not by
backend code (Step 3).

MUST NOT mark a Case C XP `covered` without a stuck-PENDING alert and an ERROR-outcome alert. Every
LI XP is watched for decisions whose webhook never arrives and decisions Taktile reports as failed.

MUST NOT push or open a PR without a yes. In `backend`, follow **Branches and PRs** in
`.agents/skills/taktile-xp/references/xp-doc-contract.md`. In `platform-configs`, follow that
section's push, PR-opening, `claude` label and reviewer rules, but
**not** its branch, stacking or base rules; see **platform-configs differs** below.

MUST NOT write in a **Proposed approach** or a 🙋 callout. The doc is approved before this skill
runs, so coverage and PR links go in the **Engineering notes** toggle and **Change log** rows.

When `taktile-xp-build` invokes this skill, MUST NOT write to Notion: return what to record and let
build write it. Write Notion only when run standalone.

## platform-configs differs

The shared contract's branch rules are written for the backend stack. In `Faire/platform-configs`:

| Rule        | backend (shared contract)                     | platform-configs                                                             |
| ----------- | --------------------------------------------- | ---------------------------------------------------------------------------- |
| Branch from | `origin/green`, or the backend layer below it | `origin/main` (`git fetch origin main`); there is no `green`                 |
| Stacking    | each layer on the one below                   | never stacked on a backend branch; one standalone branch                     |
| Branch name | `<handle>/taktile-<xp-short-name>-08-…`       | `<handle>/taktile-<xp-short-name>-monitors`                                  |
| PR base     | `main` (bottom) or the branch below           | `main`                                                                       |
| Compare URL | `https://github.com/faire/backend/compare/…`  | `https://github.com/faire/platform-configs/compare/main...<branch>?expand=1` |

Push (`git push -u origin <branch>`, STOP on an auth failure), the connector → `gh` → compare-link
order for opening the PR, the `claude` label, and requesting the
doc's `Eng reviewer` all apply unchanged. A `[TEST]` doc never pushes in either repo.

## Step 0 — Gate and inputs

Run the shared build gate for the Rollout & monitoring part, unless `taktile-xp-build` already did.
Read the doc's Rollout & monitoring section: its **Proposed approach** (what monitoring covers this
XP and who it alerts), the Engineering notes, and its optional 🙋 box, which may name someone else
who should hear about problems. Who to alert comes from the approach. If the 🙋 box names someone
the approach leaves out, say so and ask whether to record them in the doc first (a change-mode
edit); never add a recipient the approach doesn't name.

## Step 1 — Which case is this?

| Case                   | When                                                                                                                                                                            | What this skill does                                                                            |
| ---------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------- |
| **A. Shared pipeline** | The XP is built on the shared limit-increase pipeline (layers 2–7 extended the `LimitIncrease*` classes)                                                                        | Confirm coverage (Step 2). No PR                                                                |
| **B. Extra alerting**  | Case A, and the approach asks for something the shared monitors don't give: another recipient, a different threshold for this XP, or an alert on a log line only this XP writes | Case A, plus a `platform-configs` PR adding monitors for this XP                                |
| **C. New pipeline**    | The XP has its own outcome, fetch or apply path (a new kind of action, approved in the doc)                                                                                     | Make the pipeline's failures log in the shape below (Step 3), and add its log monitors (Step 4) |

Tell Ops in one sentence which case applies and what it means for them. Say the XP is watched only
once its coverage result is `covered`:

| Case | Coverage result is `covered` when                                                                                                      | Until then                                                                                   |
| ---- | -------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------- |
| A    | All four Step 2 checks pass (check 4 confirms the stuck-PENDING validator covers this flow)                                            | `not covered: <failed check>`, or `pending: stuck-PENDING validator` when only check 4 fails |
| B    | All four Step 2 checks pass and the `platform-configs` PR from Step 4 is merged                                                        | `pending: monitors PR <link>`, plus `stuck-PENDING validator` if check 4 fails               |
| C    | Step 3's log lines are deployed, the `platform-configs` PR from Step 4 is merged, and stuck PENDING is covered by a validator (Step 3) | `pending: log lines deployed and monitors PR …`, plus `stuck-PENDING validator` if needed    |

For case A, for example: "This XP is watched by the same alerts as the other limit-increase XPs;
nothing new to set up."

## Step 2 — Cases A and B: confirm coverage

The shared monitors match log lines written by shared code, but only for flows that code handles.
Confirm checks 1–3 on this stack's diff (or on `origin/main` when standalone), and check 4 in
Taktile:

1. **The webhook is claimed.** `TaktileLimitIncreaseSetting.getLimitIncreaseFlowSlugs` returns this
   XP's slug setting (`TAKTILE_<XP>_WORKFLOW`; the storage layer adds it). Without it,
   `TaktileLimitIncreaseOutcomeHandler` returns before it logs anything, the row stays PENDING, and
   fetch and apply never run, so the unknown-decision, ERROR-outcome, bad-recommended-limit and
   apply-abort monitors cannot see this XP. Only the trigger-failure monitor and the stuck-PENDING
   validator would.
2. **The trigger goes through `LimitIncreaseTaktileClient`**, not a copy, so trigger failures carry
   this XP's `workflow_type`.
3. **No monitored log line was reworded** (the five messages in `monitoring.md`).
4. **The live flow times out within 12 hours.** The stuck-PENDING validator's 13-hour threshold
   assumes a decision waits at most 12 hours in Taktile before an ERROR webhook ends it. Check it
   read-only with the Taktile connector: find the live version with `flows__read_live_traffic`,
   search it for `webhook_connection_node` and manual-review nodes, then read each with
   `flows__read_node` and look at `meta.config.webhook_timeout_config`. Every pausing node needs
   `timeout_action: fail`, and on each path to the output their timeouts must add up to 12 hours or
   less: two 12-hour nodes in a row let a healthy decision wait about 24 hours. A flow with no
   pausing nodes finishes in seconds and passes. Taktile's default for these nodes is 60 days, so
   a missing timeout fails the check.

If check 1, 2 or 3 fails, STOP: the XP is not covered, and the fix belongs to the layer that owns
that code. Name it: storage for the slug claim, trigger for the client, and for a reworded message the
layer that changed it (standalone, the code that writes it), which restores the original text.
These messages are shared by every limit-increase XP, so changing one is a design change for Eng
(`monitoring.md`), never part of an XP build.

If check 4 fails, the validator needs adjusting for this XP, and the coverage result is
`pending: stuck-PENDING validator`. Put the finding (the pausing nodes, their timeouts and the
longest path total) in the Engineering notes paragraph (Step 5) and on the hand-back list of what
is left for Eng. Without the Taktile connector, record the timeout as `Unknown — <flow owner>` in
the same two places, with the same coverage result until the owner confirms it.

When all four pass, case A is `covered` by the shared Taktile limit-increase log monitors,
including the ERROR-outcome alert, and by the stuck-PENDING validator (Step 5).

## Step 3 — Case C: make the new pipeline monitorable (backend)

Each failure a person should act on needs one log call with a fixed message and structured
metadata, as `LimitIncreaseTaktileClient` does: a stable message string, plus `workflow_type` and
an `endpoint_name` or step name in the metadata map. Put identifiers (retailer token, decision id)
in metadata, never in the message, so the monitor can match the message exactly. Use `error`, or
`warn` when the code drops the item and a later safety net retries it. Follow the `logging` skill.

Cover: the Taktile call failing, a webhook for an unknown decision, the decision's output present
but unusable (no recommended value, or not a number), and the action failing or aborting.

Two more are required for every Case C XP, because they are what Ops asked for first:

- **The webhook reports ERROR.** Log once, at `error`, where the outcome handler moves the decision
  to ERROR, with `workflow_type`, `vendor_decision_id` and `retailer_token` in metadata, as
  `TaktileLimitIncreaseOutcomeHandler` does. A pipeline whose webhooks that handler already claims
  inherits it.
- **The webhook never arrives** (stuck in PENDING). Nothing logs for an absent event, so something
  must look for it, and that is never backend code. The hourly datascience SQL validator
  `no_taktile_limit_increase_decisions_stuck_pending` reads
  `ANALYTICS.PRODUCTION.TAKTILE_DECISIONS` for rows that have been `PENDING` for 13 to 16 hours,
  measured from each run's `data_interval_end`, grouped by `WORKFLOW_TYPE`, posts to
  `#pod-fintech-and-ops-eng` and opens a P2 Jira ticket. Its 13 hours is fixed for every workflow
  type. Stuck PENDING is covered when both hold:

  - the pipeline stores its decisions in `taktile_decisions` under a workflow type ending in
    `_LIMIT_INCREASE` (the validator filters on that suffix, so it sees such a type with no change,
    even one missing from `LimitIncreaseWorkflows.TYPES`, and never sees other Taktile types), and
  - the flow passes Step 2's check 4: its pausing nodes add up to 12 hours or less on each path
    to the output, each with `timeout_action: fail`.

  Otherwise the XP needs a new or adjusted validator in the `datascience` repo. This skill does
  not write it: the XP stays `pending: stuck-PENDING validator` (Step 1) and the doc names it as an
  open item for Eng.

Do **not** monitor the output not being ready yet. Taktile returns it a few minutes after the
webhook, and the fetch job logs a warning and retries; that is normal retry noise, as
`FetchLimitIncreaseDecisionDataJobHandler` shows. Give it a message distinct from the "unusable"
one, so no monitor's exact match can catch both.

These log lines belong in the layer that adds that code, not here. Under `taktile-xp-build`, if they
are missing, STOP and name that layer. Standalone, when that code is already merged without them,
add them on `<handle>/taktile-<xp-short-name>-08-monitoring` from `origin/green` per the shared
contract.

## Step 4 — Cases B and C: the monitors (`platform-configs`)

1. **Find the repo.** `git -C ../platform-configs rev-parse --show-toplevel`. If there is no clone
   beside `backend`, say the monitors live there and offer to write the file for the Eng reviewer
   to open; do not clone it. Read its `AGENTS.md`.
2. **Branch** per **platform-configs differs**: clean working tree (or a git worktree), then
   `git fetch origin main` and
   `git checkout -b <handle>/taktile-<xp-short-name>-monitors origin/main`.
3. **Pick each query's service.** A log monitor sees only lines from the `service:` it names. For
   each monitored line, find which deployable runs the code that writes it: job handlers log from
   `backend-worker`, while HTTP handlers (an inbound webhook action, say) log from `backend-web`
   or their own service, never plain `backend`. Confirm with a Datadog log search for the message when the tools are
   connected; otherwise say the service is inferred from code. Never copy a scope you have not
   checked. Scope every query to `env:production`, so staging traffic never opens a ticket. Case B
   lines written by shared LI code reuse that file's `local.li_log_scope`.
4. **Write the file** in `infra/terraform/value/datadog-monitors/fintech-and-ops/`, modelled on
   `monitors_limit_increase_taktile.tf`: log alerts matching the exact message, grouped by
   `@workflow_type` where the log has it. Case B adds resources to that file, filtered to this XP.
   Case C adds `monitors_taktile_<xp-short-name>.tf` with its own scope local. Reuse the folder's
   `local.tags`, end every message with `${local.disclaimer}` and
   `@slack-datadog-pod-fintech-and-ops-monitors` (plus any recipient the doc asks for), and copy
   the Jira settings from the existing file. Use one `critical` threshold and no `warning`: the Jira
   message fires on any notification, so a warning would open a ticket too. Never page unless the
   approach says so. Case C always includes an ERROR-outcome monitor (3 or more per
   `@workflow_type` in 1 hour, unless the approach sets another threshold), modelled on monitor 5
   in `monitors_limit_increase_taktile.tf`. Stuck PENDING is the validator's job (Step 3), never a
   log monitor.
5. **Check it.** Validate each query with the Datadog tools if they are connected
   (`validate_monitor_definition`), and run the repo's formatter and `trunk check` on the file. If
   the Datadog tools aren't available, say the queries are unvalidated and ask the Eng reviewer to
   check the Spacelift plan.
6. **PR.** Get a yes, then push and open the PR in `Faire/platform-configs` per **platform-configs
   differs** (base `main`), following its `pull_request_template.md`: **Overview** names the XP and
   the doc; **Rollout** says the plan only adds monitors (N to add, 0 to change or destroy), and for
   case C that it merges after the backend change that writes the log lines is deployed. Request
   the doc's `Eng reviewer`.

## Step 5 — What to record in the doc

Prepare, never in a **Proposed approach**:

- **Engineering notes** paragraph (appended; never replace what is there): the case, which monitors
  cover this XP and where they notify, the `service:` each new query uses, any PR links, and
  Step 2's check 4 result when it failed or is unknown.
- **Change log** row per PR this skill opened: today's date, "Monitors for the XP" (or "Log lines
  for the XP's monitors"), section "Rollout & monitoring", the PR link, **Reviewed by** blank.
  Case A opens no PR, so it adds no row.

Under `taktile-xp-build`, return these in the hand-back; build writes them. Standalone, show the
exact changes, get a yes, then write them.

## Hand back

To `taktile-xp-build`, the first line is about the backend `08-monitoring` branch. When this skill
committed nothing there (every Case A and B run, and Case C whose log lines came with earlier
layers), it is exactly:

```text
no change needed
```

Then, separately: the case; the coverage result from Step 1's table; any `platform-configs` PR (link, or branch when
not pushed) with its merge order (Case C: after the backend log lines are deployed); the
Engineering notes paragraph and Change log rows from Step 5; and anything left for Eng (unvalidated
queries, an inferred service, a missing clone, a failed or unknown check 4).

Standalone, report the same to Ops. `taktile-xp-go-live` does not start the production rollout
until the coverage result is `covered`.
