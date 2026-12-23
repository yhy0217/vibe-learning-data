---
name: impression-validator-root-cause-analysis
description: >
  Use when a logging validator regression from the sql_validation_daily DAG, or a bug report about
  event-logging data (an impression, click, page-visit, or search event missing a required field or
  its matching counterpart, or legacy and revamp events that disagree), needs its cause found in the
  event-emitting code — e.g. "the brand_impressions failures on
  /category-page/global_browse_recommended_brands are a real regression, find the root cause" or
  "which PR broke brand_surface_container for this surface?". Traces the emitting backend or client
  code to the specific gap and the PR that introduced it. Step 2 of 3 in the Jira automation, between
  triage-impression-validator-surfaces and impression-validator-fix-pr. Not for runtime stack-trace
  bugs (→ backend-rca-generalist).
metadata:
  id: 367ae24b-f55a-4ad1-b6d5-b86541c99a83
  version: 3
  product_area: PRODUCT_TILE
  spec_kind: rca-troubleshooting
---

# Root-cause a logging validator regression

This is **step 2 of a three-skill workflow** for event-logging data-quality alerts ("impression
validator" in these skill names is historical — the workflow covers every logging check in
`sql_validation_daily`):

1. `triage-impression-validator-surfaces` — finds the affected surfaces/containers and the missing
   field, and classifies real regressions.
2. **impression-validator-root-cause-analysis** (this skill) — traces the emitting code and finds
   the introducing PR and the exact gap.
3. `impression-validator-fix-pr` — implements the fix and opens the PR.

Use this skill once you have a **real regression** from step 1: a specific surface/path and the
required field it's missing (e.g. surface `/category-page/global_browse_recommended_brands` missing
`brand_surface_container`). If you don't yet know the affected surface and field, run
`triage-impression-validator-surfaces` first.

Two callers run this skill:

- **The Jira automation** (`impression_validator_jira`) runs it as step 2 and posts the report on
  the validator ticket.
- **An RCA pipeline** such as Fab runs it on a bug report. The pipeline decides where the report
  goes and what shape it takes; this skill gives the investigation.

## Prerequisites

- **Read access to the emitting repo** (`Faire/backend`, or the relevant client repo such as
  `Faire/frontend`) is required to trace the code and find the introducing PR — via a **GitHub MCP**
  server or a local checkout of that repo. Without it you can classify the failure shape but can't
  confirm the concrete file/symbol or the introducing PR; say so in the report rather than guessing.

## Inputs you need from step 1

- The **table** and **failure reason** (e.g. `brand_impressions` / `missing_brand_surface_container`).
- The **affected surface(s)** — the decoded `path` (backend) or context/`PARAMETERS` (client).
- The **platform** (web / iOS / Android / backend) — decides which repo to search first.
- The approximate **onset date** of the regression (helps bound the `git log` / PR search).

Without step 1 output (a bug report rather than a triaged validator ticket), take the table, check,
and failure reason from the report, then run step 1 yourself with
`triage-impression-validator-surfaces`: its Hard rules, Workflow, and `reference.md`. Skip only its
Jira prerequisite and its Output section.

- **Classify before you trace.** Its spoofed-vs-regression classification still applies. Continue
  here only for a real regression; report a spoofed or low-traffic slice as such, with its numbers,
  and do not look for a code gap.
- **No Snowflake access** is a blocker, not a question for a user: report that the classification
  could not run and why, and do not trace code for an unclassified slice.
- **No locatable check:** when the report does not name a check you can locate, say so rather than
  guessing.

## Start client-first

**Most impression regressions are client-side.** Begin in the client repo for the failing platform
(`Faire/frontend` for web, the iOS/Android app repos for mobile) — that's where a new surface or
component most often ships without wiring the required field. Only move to the backend when the
platform is backend, the failure spans all platforms (suggesting a shared/response-level cause), or
the client is clearly receiving the field correctly. If step 1 found a single-platform failure, that
platform's client is almost always where to look.

## Workflow (the runbook's root-cause steps)

On the platform that emits the bad event (client-first, then backend):

1. **Locate the surface** using the decoded context/path string and its constant (event-name
   constant, recommender, or component) in the failing platform's repo.
2. **Map the missing field to the concept that should set it.** Find where the failing field is
   populated when the surface records impressions, and the registry/converter/mapping that derives
   it (see `reference.md` for the general approach). Discover the concrete files/symbols in the
   emitting repo — don't assume names.
3. **Find recent changes** to that surface around the monitor's fire time (`git log`,
   `search_pull_requests`). The common shape: a recent PR added a surface/event but not the matching
   attribution mapping, so the required field is null.
4. **Widen if needed.** If there's no single surface or the failure is widespread, inspect the
   shared tile/impression-recording framework for recent changes. Also confirm whether a "client"
   gap is actually a backend response change (the field isn't in the response the client receives).
5. **Identify the introducing PR** (number, author, reviewers) and the **specific gap** (missing
   mapping, missing enum value, unwired field, etc.).

## Common shapes by failure reason

- **Missing surface/container field** (e.g. a `*_surface_container`): a new surface or event name was
  added but not registered in the mapping/converter that derives that field. Look at the per-surface
  recorder/producer and the registry it should have been added to.
- **Missing identifier** (e.g. `request_id`, a data-fetch id): the new surface records impressions
  but doesn't thread the identifier through, or it isn't established at the request entry point.
- **Missing context / visit / impression id (client)**: a new component records without wiring the
  attribution context. Also check whether the backend response even includes the field the client
  needs.
- **Mismatch check** (viewport vs product/brand impressions): impressions are logged for a surface
  not yet on the matching allowlist, or the client isn't emitting the corresponding events.

In every case, confirm the concrete files/symbols in the live emitting repo rather than assuming
names. See `reference.md` for the general approach.

## Output

Whichever caller runs it, the diagnosis covers:

- **Root-cause location**: the specific file/function with the gap, on the emitting platform.
- **Introducing PR**: number, author, reviewers, and the change that triggered the regression.
- **What is missing**: the exact wiring gap (e.g. "the new surface's event name isn't registered in
  the mapping that derives the missing field; a matching enum value may also be missing").
- **Constraints for the fix**: anything the implementer must respect (e.g. naming-convention or
  schema tests that guard the field's allowed values).
- **Confidence** (high / medium / low) in the root cause and introducing PR, with a one-line
  rationale.

**In the Jira automation**, post the report as a comment on the validator ticket so the diagnosis
lives with the alert. Keep it to **at most two short paragraphs per distinct root cause** (about 3
sentences each). Put links, `path:line` references, and PR numbers inline. Leave out search
narration, raw query output, and the slices you ruled out.

1. **Root cause**: the file/symbol with the gap on the emitting platform, exactly what is missing
   (e.g. "the new surface's event name isn't registered in the mapping that derives
   `brand_surface_container`"), and the introducing PR with its author and reviewers. End with the
   confidence (high / medium / low) and a short reason.
2. **Next step**: the concrete fix, plus any constraint the implementer must respect (e.g. a
   naming-convention or schema test that guards the field's values). At high confidence, say it is
   handed to `impression-validator-fix-pr` with review routed to the introducing PR's author and
   reviewers. At medium/low, say a human should implement it and name the one check that would
   raise confidence. Confidence gates step 3: only a **high-confidence** root cause auto-drafts a
   code fix.

When several candidates share one root cause, report them together. Give each distinct root cause
its own two-paragraph block.

**When there is no root cause to report** (a spoofed or low-traffic slice, missing Snowflake or repo
access, or no locatable check), post one short paragraph instead: the outcome, the evidence behind
it (the slice's numbers or the exact blocker), and the one action that closes or unblocks the ticket
(e.g. tune the threshold, grant access). If repo access is missing but the failure shape is known,
include that shape. Never invent a file, PR, or root cause to fill the two-paragraph format.

**In another RCA pipeline**, write the diagnosis in that pipeline's findings and report format, and
leave publishing and the fix to it.

Name the introducing PR's author in plain text for context — **do not `@`-mention/tag anyone**.

Never implement the fix here.
