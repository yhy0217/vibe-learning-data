# issue-ops package

Issue tracker–agnostic agentic workflows for triage, RCA, and fix automation.
These are generalized ports of the Jira-specific workflows in `ai-executor/`, supporting
both **Jira** and **Linear** as issue trackers.

## Agents

| Agent                      | Purpose                                                                               | Based on                                                |
| -------------------------- | ------------------------------------------------------------------------------------- | ------------------------------------------------------- |
| `issue_triage`             | Triage an issue: duplicates, priority, product area; Brand-pillar engineer assignment | `ai-executor/jira_triage.yaml`                          |
| `customer_impact_analysis` | Analyze customer impact of changes in an issue                                        | `ai-executor/jira/customer_impact_analysis.yaml`        |
| `faire_rca`                | Root cause analysis (Linear-first)                                                    | `ai-executor/faire_rca.yaml`                            |
| `faire_fixer`              | Automated bug fix delegation (Linear-first)                                           | `ai-executor/faire_fixer.yaml`                          |
| `route_issue`              | Route one issue/project using quoted LLM signals and deterministic scoring            | Read-only typed decision for root Samurai orchestration |

> **Originals untouched.** The `ai-executor/` copies remain for Jira automation triggers and
> existing delegates. These `issues/` copies are the new canonical forms for dual-tracker use.

## Tracker detection

All agents accept an optional `tracker` input (`jira` or `linear`).

| Agent                      | Default tracker |
| -------------------------- | --------------- |
| `issue_triage`             | `jira`          |
| `customer_impact_analysis` | `jira`          |
| `faire_rca`                | `linear`        |
| `faire_fixer`              | `linear`        |

**For Jira tickets** (FD-\*, BI-\*, MKG-\*, ITIAM-\*): pass `tracker: jira` or rely on the default.
**For Linear tickets** (CLI-\*, ENG-\*, etc.): pass `tracker: linear` or use the `faire_rca`/`faire_fixer` agents directly (they default to linear).

`route_issue` predates this convention and uses its own optional `source` input (`JIRA` or
`LINEAR`) instead of `tracker`; when omitted for an issue, it auto-detects by trying Jira first,
then Linear. Linear project targets use either a project UUID or exact project name. Project URLs
are unsupported by the current MCP.

## Linear write-tool status

All Linear MCP tools — read (`fetch_linear_issue`, `search_linear_issues`,
`fetch_linear_project`, `search_linear_projects`) and write (`update_linear_issue`,
`comment_on_linear_issue`, `assign_linear_issue`) — are now available.

| Agent                      | Linear writes                                                                                                                         |
| -------------------------- | ------------------------------------------------------------------------------------------------------------------------------------- |
| `issue_triage`             | Live — labels, priority, product area, and Brand-pillar engineer assignment (`assign_linear_issue`)                                   |
| `faire_rca`                | **Report-only** — label/comment steps still note what _would_ happen (`TODO (Linear write)` comments); not yet migrated to live calls |
| `faire_fixer`              | Live — calls `comment_on_linear_issue` directly to post the fix-task status comment                                                   |
| `customer_impact_analysis` | None — only reads Linear (`fetch_linear_issue`)                                                                                       |
| `route_issue`              | None — reads issue/project state and returns a typed decision; root Samurai owns any task creation                                    |

## Invocation

```bash
# Triage a Jira ticket
faire agent run issues/issue_triage \
  --template-var ticket_key=FD-123456 \
  --template-var tracker=jira

# Triage a Linear ticket (live label/comment/assignment writes)
faire agent run issues/issue_triage \
  --template-var ticket_key=CLI-352 \
  --template-var tracker=linear

# RCA for a Linear issue (default)
faire agent run issues/faire_rca \
  --template-var ticket_key=CLI-352

# RCA for a Jira ticket
faire agent run issues/faire_rca \
  --template-var ticket_key=FD-123456 \
  --template-var tracker=jira

# Dry-run a Linear issue (exactly one target is required)
faire agent run issues/route_issue \
  --template-var issue_key=CLI-350 \
  --template-var source=LINEAR \
  --template-var dry_run=true

# Direct project entry by UUID (exact name also works via project_name)
faire agent run issues/route_issue \
  --template-var project_id=98545a59-9615-0000-0000-000000000000 \
  --template-var dry_run=true
```

## route_issue flow

High-level pipeline (see `issues/route_issue.yaml` for full prompts and scorer gates):

Unlike the other issue agents, `route_issue` uses the official Linear read tools
`get_issue`, `list_issues`, `get_project`, and `list_projects`.

```mermaid
flowchart TD
  A[validate_target] --> B[fetch_and_extract_signals sonnet]
  B --> C[validate_extraction]
  C -->|needsOpusFallback| D[extract_signals_fallback opus]
  C --> E[merge_signals]
  D --> E
  E --> F[score_route]
  F -->|mayAskHuman, no answer| G[prepare_question_request]
  G --> H[questionRequest to root ask_question]
  F -->|human_clarification_answer| I[apply_human_clarification]
  F -->|no ask| J[finalize_route]
  I --> J
  J --> K[format_routing_decision script]
  K --> L[SPAWN, PROPOSED, or BLOCKED to root]
```

- **validate_target** — XOR exactly one of `issue_key`, `project_id`, or `project_name`; write
  authoritative `workflow_input.json` (v1).
- **fetch_and_extract_signals** — Sonnet MCP fetch/normalize → `source_material.json` plus compact
  typed extraction → `extraction.json`.
- **validate_extraction** — deterministic merge preflight; sets `needsOpusFallback` when Sonnet
  extraction is malformed or unmergeable (not for empty-but-valid extraction or ambiguous routing scores).
- **extract_signals_fallback** — at most one Opus re-extraction pass when validation fails.
- **merge_signals** — deterministic merge of source material and extraction → `signals.json`.
- **score_route** — deterministic Python scorer → `routing.json` (`route`, `openQuestions`,
  `mayAskHuman`, `maySpawn`).
- **prepare_question_request** — deterministic `questionRequest` for the root ISSUE_ROUTING agent;
  `samurai_internal:ask_question` is root-only (not available inside workflow delegates).
- **apply_human_clarification** — second-pass script applying `human_clarification_answer`.
- **finalize_route** — rescore after clarification; never re-opens `mayAskHuman`.
- **format_routing_decision** — deterministically returns `SPAWN`, `PROPOSED`, or `BLOCKED` with an
  exact proposed payload; the payload's `idempotenceKey` is the sole source of truth for retry
  stability. The root Samurai session owns spawning.

The executable helper scripts load `route_issue_common.py` by file path because they run both as
standalone scripts and through file-based test loaders without a Python package/import path.

**Route families (decision sketch):**

- **ISSUE_RCA** — diagnosis / root-cause intent (`explicit_diagnosis`, `task:diagnose`, etc.).
  Proposed-only in v0; returns Samurai payload, no spawn.
- **ISSUE_CONTINUE** — resume an existing project graph with typed child issues or explicit
  `spec-apply` caller intent. Mainly project entry / usable graph; a project-associated `task:plan`
  control issue is **not** auto-mapped to PLAN — it needs grounded `project_root_control_issue`
  evidence plus a usable typed graph. Proposed-only in v0.
- **PLAN_AND_CREATE_PR** — localized, single-layer fix or `task:code` child. Returns `SPAWN` when eligible.
- **PLAN_AND_CREATE_STACK** — explicit ordered multi-layer work. Returns `SPAWN` when eligible.

## route_issue examples

End-to-end routing outcomes (LLM extracts signals; Python scorer is authoritative):

### Example 1 — localized frontend bug → PR decision

- Input: `issue_key=FD-1234`, description grounded to one frontend file, `repository=frontend` (or
  grounded repo from issue text), `dry_run=false`
- Route: `PLAN_AND_CREATE_PR` in `frontend`
- Notes: small single-domain fix; returns exact assignment payload and idempotence key when eligible

### Example 2 — ordered multi-layer feature → stack

- Input: `issue_key=CLI-350`, description quotes explicit order "1) migration 2) backend API 3)
  frontend UI", grounded `repo`
- Route: `PLAN_AND_CREATE_STACK`
- Notes: exact proposed payload includes `graphite: true` when eligible

### Example 3 — unclear scope → fail-closed

- Input: `issue_key=CLI-123`, `source=LINEAR`, vague description ("Improve export experience") with
  no layers or repo
- Route: may set `openQuestions`; `mayAskHuman=true` at most once when trusted Samurai task source
  exists
- Notes: no PR fallback; timeout or missing human source preserves questions and does **not**
  spawn; after trusted clarification, spawnable PR/stack routes with a grounded repo may spawn

### Example 4 — diagnosis intent → ISSUE_RCA (proposed-only)

- Input: `issue_key=CG-200`, labels include `task:diagnose`, description describes unknown checkout
  failures
- Route: `ISSUE_RCA`
- Notes: returns `PROPOSED` with a proposed Samurai payload

### Example 5 — continue existing project graph → ISSUE_CONTINUE (proposed-only)

- Input: direct `project_id` with typed child issues (`task:code`, `task:plan`, etc.) and usable
  project state, or caller context with explicit `spec-apply` intent
- Route: `ISSUE_CONTINUE`, `targetType=PROJECT`
- Notes: project entry / resume graph requires a usable typed graph

The router's terminal output is minimal: `version`, `outcome`, `route`, `reason`, an exact
`proposedSamuraiPayload` (when applicable), a `questionRequest` (when applicable), and an
`artifactReference` pointing at the invocation-scoped `signals.json`/`routing.json` artifacts where
detailed evidence (quoted signals, scores, target/action/repo fields, open questions) actually
lives. It never creates a task. For `SPAWN`, `proposedSamuraiPayload` contains only valid
`assign_work_to_samurai` arguments; that tool derives its internal request/task types. The root
Samurai session must pass those arguments — including the `idempotenceKey`, the sole source of
truth for retry stability — unchanged.

For a control issue associated with a project, `routing.json` keeps `entryTargetId` for the
initiating issue while `targetType=PROJECT` and `targetId=<parent project UUID>` identify the graph
being planned or continued. Direct project entry has the same entry and operating target. V0 does
not write project graphs; future graph CRUD requires human confirmation.

`spec-apply` remains mapped to `ISSUE_CONTINUE` through explicit caller context/route intent. It is
not a Linear `task:*` label, and v0 does not add a new `ISSUE_APPLY` TaskType.

Linear project classification uses only an exact project fetch and up to 100 project issues'
labels/statuses. The current MCP does not expose relation, sub-issue, document, linked-PR, or agent
session data, so the router does not infer those. Clarification uses Samurai's automatic
`source_assignee_email` resolution only when both current Samurai task tokens and known human
source metadata are available. Unknown or service-account sources remain open questions and
receive no DM. The fetched issue assignee is used only for the preserved PR-work assignment.
V0 allows at most one clarification attempt: `score_route` may set `mayAskHuman=true` once,
`finalize_route` never re-opens it. After a successful clarification (`asked_human=true`),
spawnable routes (`PLAN_AND_CREATE_PR` / `PLAN_AND_CREATE_STACK`) with a grounded repo may set
`maySpawn=true` when `dry_run=false`. `ISSUE_RCA` and `ISSUE_CONTINUE` remain
proposed-only for their own reasons (not in the spawnable route set).

Existing-work clarification uses an exact trusted `human_decision` contract. `CONTINUE` returns a
proposed `ISSUE_CONTINUE`; `STOP` returns a terminal no-route result with no open question; and
`REPLACE` bypasses the blocking status once and deterministically rescores the already extracted
evidence. `CONTINUE` and `STOP` remain proposed-only; `REPLACE` may spawn when rescoring selects a
spawnable PR/stack route with a grounded repo. Unknown or negated freeform answers
are rejected rather than inferred.

The deterministic scorer loads `workflow_input.json`, stamps authoritative `dry_run`, `target.type`,
explicit `source`, TRUSTED_CALLER `caller_context` / `repository_override` sources, and override
`repo` fields into `signals.json` before validation,
separates initial vs final scorer phases, binds structural `labels` to a `labels` source, rejects
obvious injection-shaped control-plane overrides in untrusted quotes (including `spawn <route enum>`
without benign domain wording), and treats incomplete fetch, invalid extraction after fallback,
and malformed source material as terminal proposed-only output. Exact quotes prove provenance,
not semantic truth; `fetch_complete` and pagination metadata are still LLM-normalized.

Scoring weights and the minimum score/lead live in `issues/scripts/route_issue_scorer.py`.
Thresholds are provisional: calibrate them by changing scorer fixtures and centralized constants,
not by editing workflow prompts. Routing output includes per-route `scores` and `scoreEvidence` to
support tuning.

### Intentional behavior changes from the legacy PR/stack-only router

| Topic                 | Legacy (`main`)                                               | v0 hybrid router                                                                                 |
| --------------------- | ------------------------------------------------------------- | ------------------------------------------------------------------------------------------------ |
| Routes                | `PLAN_AND_CREATE_PR` / `PLAN_AND_CREATE_STACK` only           | Adds `ISSUE_RCA` and `ISSUE_CONTINUE` (proposed only)                                            |
| Clarification timeout | Defaulted to `PLAN_AND_CREATE_PR`                             | Fail-closed: preserves `openQuestions`, does not spawn                                           |
| `dry_run`             | Skips spawn only                                              | Authoritative workflow input; scorer ignores forged `signals.dry_run` and also skips `ask_human` |
| Stack trigger words   | Plain "migration"/"refactor"/"schema change" could bias stack | Only explicit stack or ordered schema→API→UI layers force stack                                  |
| Evidence              | LLM chose route directly                                      | LLM extracts quoted signals; Python scorer is authoritative                                      |
| Project roots         | N/A                                                           | `project_root_control_issue` from labels/caller context or direct `PROJECT` target               |
| Prompt injection      | Untagged issue text in prompts                                | Trusted/untrusted sections; `sources` + `source_id` grounding                                    |

`model: opus` remains the workflow default alias for fallback operations. Sonnet is the default
fetch+extract pass; evaluate extraction quality against each alias's resolved runtime model
in Samurai, not an assumed literal model identifier.

### Regression eval corpus (deterministic)

`issues/evals/route_issue_golden_cases.yaml` is a versioned, machine-readable corpus of scorer
fixtures covering legacy localized-bug→PR, ordered multilayer→stack, adversarial override text,
`ISSUE_RCA`/`ISSUE_CONTINUE`, IPB `task:code`, incomplete-fetch terminal behavior,
forged `dry_run`, forged initial clarification, forged caller_context/repository_override,
injection-shaped explicit stack and `spawn <route enum>`, forged labels,
post-human trusted `explicit_route` (spawnable PR/stack when repo grounded), untrusted `explicit_route` rejection,
contradiction rejection, and `project_root_control_issue` grounded from labels. `repo` requires
`repo_source_id`/`repo_quote` with whole-token grounding when non-null.
`faire-agent-testing/tests/agents/test_route_issue_scorer.py` validates corpus shape and expected
routes via `classify_signals()`.

**Not yet proven without a workflow execution harness:** end-to-end LLM extraction fidelity (whether
the live extractor emits valid `sources`/`signals` for real Jira/Linear issues), alias-model prompt
compliance under production Samurai runs, and MCP pagination edge cases in the wild. Those require
credentials plus a trace-eval runner that does not exist in this repo today.

## Concept mapping

| Concept            | Jira                          | Linear                              |
| ------------------ | ----------------------------- | ----------------------------------- |
| Priority Critical  | P0                            | Urgent (1)                          |
| Priority High      | P1                            | High (2)                            |
| Priority Medium    | P2                            | Medium (3)                          |
| Priority Low       | P3                            | Low (4)                             |
| Labels             | issue labels                  | issue labels                        |
| Product area       | Product Area custom field     | team / project                      |
| Close as duplicate | `CloseAsDuplicate` transition | Duplicate state + relation          |
| Search             | JQL                           | `linear:search_linear_issues` query |
