---
name: data-impact-check
description: >-
  Scan a backend/frontend PR diff or experiment ramp for downstream data
  impact on canonical.visits, canonical.retailers, and the retailer
  low-latency LTV pipeline. Use when asked to "check data impact", "scan
  downstream data impact", "will this PR break a pipeline", "is this
  experiment risky for data", "does this change affect canonical", or before
  ramping a signup/onboarding/session/event-logging experiment. Posts a
  non-blocking risk comment on the PR.
always_review: true
include_summary: true
metadata:
  product_area: AI_TOOLS
  id: b7e4c2a1-3f6d-4a9e-9c21-8d5f0e2a7b34
  version: 4
scope_filter:
  paths:
    - "**/*.kt"
    - "**/*.ts"
    - "**/*.tsx"
    - "**/*.swift"
    - "**/*.sql"
    - "**/*.proto"
---

# Data Impact Check (MVP)

Given an upstream change — a **backend/frontend PR** or an **experiment
launch/ramp** — decide whether it plausibly breaks a **downstream data
contract** on a small set of high-value assets, and produce a short
**risk report for a human to review**. This skill does **not** decide "how
much" impact there is or auto-block anything; it flags "this needs a human
who owns the downstream pipeline to look."

> `always_review: true`, `scope_filter` and `include_summary: true` above mean Faire
> Review selects this skill for every PR that changes a Kotlin, TypeScript, Swift,
> SQL or proto file and posts its risk report as the PR's top-level summary comment,
> in addition to any inline findings, which must anchor on one of those files.

This is the forward direction of
[`data-oncall-deep-dive-root-cause`](https://github.com/Faire/datascience/blob/master/.agents/skills/data-oncall-deep-dive-root-cause/SKILL.md)
(which goes symptom to culprit PR). That skill's own `references/pipeline-tracing.md`
(in the datascience repo, not this one) is a useful companion for how
canonical/backend layers connect.

## Why this exists (the class of failure this targets)

The hardest downstream-data failures are **behavioral / timing changes** in backend
or frontend code — **no schema change, no SQL change** — that alter _when_ or
_whether_ a critical field is populated on logged events, or _when_ an entity is
created/promoted. Schema-diff checks, staging, and per-PR CI see nothing; harm shows
up later, at real traffic volume, as a violated downstream data contract (e.g. a
pipeline readiness check that silently starts failing). This skill exists to flag
that class **before** merge/ramp.

## Guardrails (MVP)

- **In scope:** the three impact cards in `references/impact-cards/` only:
  `canonical.visits`, `canonical.retailers`, and the retailer low-latency LTV
  pipeline. If a change is clearly unrelated to these, say so and stop — do not
  invent risks for out-of-scope assets.
- **Flag for human review, not a verdict — and never block.** Output a risk tier +
  the specific assumption at risk + the mechanism + who to notify, as a **non-blocking
  PR comment**. Never claim a precise magnitude ("this will drop match rate to 40%");
  you cannot know that from a diff. Always name **both** review owners: the
  directly-impacted table's owner **and** the LTV pipeline owner. The LTV
  **primary reactor is the current RG DS on-call** in `#data-alerts-retailer-growth`
  (PagerDuty `PTMH80H`); DRI `@daniel.gleason` is fallback — do not DM the DRI first.
- **The bar is "would this break the LTV DAG?"** Every in-scope check traces to a
  readiness gate the LTV DAG actually enforces (plus its attribution / fallback). If a
  change doesn't plausibly move one of those, it's **NONE** — do not invent checks for
  data the DAG does not gate on. Minimal by design: fewer, higher-precision flags beat
  broad coverage, because this posts on real PRs and false positives erode trust.
- **Point at code, not memorized rules — and read it at the right point in time.**
  The impact cards deliberately do NOT hardcode the ETL/pipeline logic — they point
  at authoritative files. You MUST read those files fresh each run, because canonical
  ETL selection logic and LTV readiness thresholds/windows change over time. Read them
  at **latest** for a live change, or at the change's **merge-time** state when
  backtesting a historical change (see "Run mode" below).
- **Score this PR only.** Faire Review already runs on later PRs and on XP
  ramp/rollout PRs. Do not search sibling PRs or "the stack" to raise _this_
  PR's tier on work that has not landed here. A 0% CREATE that does not write
  the watched column is NONE.
  If **this** diff itself introduces the identity/timing (or FCO write)
  mechanism, that is HIGH+high **now** — even at 0% traffic, even if the HTTP
  route or XP ramp is a follow-up. "Not in production yet" is why you flag
  here: authors treat XP/rollout PRs as config and skip them. If _this_ input
  is itself a ramp / rollout, use experiment mode.

## Entry points

Detect which mode you're in from the request/input:

| Input                                                     | Mode                | Read next                           |
| --------------------------------------------------------- | ------------------- | ----------------------------------- |
| A PR URL / number / diff (backend or frontend)            | **PR mode**         | `references/workflow-pr.md`         |
| An experiment name / rollout PR / "we're about to ramp X" | **Experiment mode** | `references/workflow-experiment.md` |

If both apply (e.g. an XP rollout PR), run PR mode and then the experiment
checks — the ramp is the higher-risk event.

## Run mode: live vs backtest (decide this FIRST)

Before reading any code, decide _which point in time_ to read it at. Downstream
ETL/pipeline code gets fixed over time, so a later fix can hide the very mechanism
you're trying to catch.

| Situation                                                                                      | Mode               | Read downstream code at...                       |
| ---------------------------------------------------------------------------------------------- | ------------------ | ------------------------------------------------ |
| Assessing a **new / open / upcoming** PR, or an about-to-happen ramp (the real use)            | **Live** (default) | **latest** (working tree / `origin/master` HEAD) |
| **Backtesting** a historical, already-merged change (repro / eval / "would we have caught it") | **Backtest**       | the change's **merge-time** state                |

- **Live** is the default — read the change and every card's code pointer at their
  current state. If unsure which mode you're in, use Live and say so in the report.
- **Backtest** — get the change's merge timestamp (via `fetch_github_pull_request`;
  for a ramp, use the ramp date), then read each downstream repo (`cdm`, `datascience`)
  at its commit _as of that timestamp_. Concrete commands are in `workflow-pr.md` step 1.
  Do **not** read post-fix code in backtest mode, or you'll under-flag a real historical
  risk (exactly the trap that makes naive backtests look falsely clean).

## Workflow (both modes)

1. **Load the three impact cards** in `references/impact-cards/`. Each card lists
   its watched columns/assumptions, the "trigger surfaces" that would put it at
   risk, and pointers to authoritative latest code.
2. **Read the change.** Get the diff unless it has already been provided by the
   orchestrator's context. PR mode: `github-remote`'s `fetch_github_diff` /
   `fetch_github_pull_request`. Experiment mode: identify what the
   XP changes about signup / onboarding / session / event logging.
3. **Match against trigger surfaces.** For each card, ask: does this change plausibly
   affect _when/whether_ the watched columns get populated, or the semantics a
   downstream consumer assumes? Prefer recall — err toward flagging when a change
   touches a listed surface (signup, onboarding, session refresh, retailer identity,
   event logging).
4. **Confirm against latest code.** For any candidate hit, open the card's code
   pointers (in `cdm` for canonical ETL, in `datascience` for the LTV pipeline) and
   read how the column is actually produced/consumed _today_. This is what turns a
   keyword match into a real risk with a stated mechanism. Read both repos via the
   `github-remote` MCP server — `fetch_github_file_contents` for a known path,
   `search_github_code` first if a card's hardcoded path may have moved (see
   `workflow-pr.md` step 0). Neither repo needs a local clone.
5. **Confirm before HIGH+high.** A first-pass HIGH is a candidate, not a
   post. If you are about to write `Risk: HIGH (confidence: high)`, read
   and apply every check in `references/high-confidence-confirmation.md`
   and **refresh the conclusion** — taxonomy mapping, every emission site,
   producer SQL as it exists _now_ (or at merge-time in backtest),
   arm-vs-arm when the XP is already live. Score this PR's blast radius
   only; later PRs/ramps are flagged when those PRs land.
6. **Write the risk report** (format below) and hand off to the human/owner.

## Output contract — the risk report

Delivered as a **non-blocking comment on the PR** (advisory — never a merge gate).
Keep it under ~1 screen. Structure:

```text
### 🛡️ Data Impact Check — PR #/URL or XP name

**Risk: HIGH | MEDIUM | NONE**   (confidence: low/med/high)  ·  _advisory, non-blocking_

**What the change does:** 1-2 sentences, plain language.

**Downstream assets at risk:** (only cards that matched)
- asset — assumption at risk — mechanism: how this change could break it
  - evidence: file:line you read that encodes the assumption

**Why this might not fire in staging / per-PR CI:** (volume-dependence,
no-schema-change; ramp only if *this* PR is the ramp) — only if relevant.

**Who should review:**
- **Primary reactor — current RG DS on-call** in `#data-alerts-retailer-growth`
  (PagerDuty schedule `PTMH80H`). **Authors: paste this HIGH/MEDIUM comment into
  that channel and @ the person currently on call.** Faire Review cannot post to
  Slack — do not claim a Slack message was sent, and do not DM `@daniel.gleason` first.
- **DRI fallback:** `@daniel.gleason` (tag on the PR for visibility; not the first ping).
- **Directly-impacted table owner** (when the trigger is an upstream table): see the
  matched card's Ownership / notify section — `canonical.retailers` or
  `canonical.visits`.
- Change author (FYI).

**Not assessed:** anything out of the 3-card MVP scope you deliberately skipped
```

For **NONE**, do not post any comment block at all — not even the "Not assessed"
line. Omit the summary field, emit no inline findings, and post nothing on the
PR. Only HIGH / MEDIUM need the full block + the review tags — always naming
**both** the impacted table owner and the LTV owner (RG DS on-call as primary,
DRI as fallback).

Risk tiers:

- **HIGH** — change plausibly alters _when/whether_ a watched column is populated,
  or the semantics of a watched assumption, on a surface the card lists (e.g. signup
  identity/event-logging timing). Needs owner review before merge/ramp.
- **MEDIUM** — touches an adjacent surface (same flow/area) but the mechanism to the
  watched column is unclear; worth a heads-up.
- **NONE** — no plausible path to any of the three cards. Say why briefly.

## Confidence calibration

The risk tiers drive both outputs, on two scales for two audiences: the summary
comment uses the human-readable low/med/high qualifier from "Output contract"
above; any inline findings use the review orchestrator's required 0.0–1.0 scale.
Map risk tier to inline-finding confidence directly:

| Risk tier                                                                                                                                                                             | Inline finding confidence                                                                                                                                                                        |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| HIGH, confirmation checklist passed (taxonomy + all emitters + producer SQL at run-mode time). Arm-vs-arm only if already ramping — **not required** for a not-yet-ramped capability. | 0.8–1.0 — the only HIGH+high band. See `references/high-confidence-confirmation.md`. Do **not** drop to medium because traffic is still 0% / the XP PR has not landed.                           |
| HIGH, mechanism partly inferred (one call site, PETE name looks like the gate key, or SF/taxonomy unread)                                                                             | 0.6–0.7 — post HIGH with **medium** confidence, or drop to MEDIUM. Do not tag as high-confidence. Do **not** use this band for "not wired to production yet" when the mechanism is in this diff. |
| MEDIUM                                                                                                                                                                                | 0.4–0.6                                                                                                                                                                                          |
| NONE                                                                                                                                                                                  | no inline finding — post no PR comment at all (not even a partial block)                                                                                                                         |

## Refreshing the cards

The cards are pointers, not snapshots. When canonical ETL or LTV logic changes
materially, update the _pointers and assumptions_ in `references/impact-cards/`,
not memorized SQL. See each card's "How to refresh" note.

## Anti-patterns

False positives erode trust in an `always_review` skill, so these are hard rules,
not judgment calls (see the LTV card's "What NOT to flag" for the full list):

- **Flagging DS-internal changes** — edits to the LTV DAG, its SQL, model configs,
  or the readiness thresholds themselves. That's the owner's own code, not an
  _upstream_ data risk.
- **Flagging downstream feature-table internals** (`production.*`,
  `etl_datascience.*`, `etl_knowledge_graph.*`, and similar) when the change does
  not alter how the underlying event/entity is produced.
- **Flagging metadata / plumbing** — ownership/oncall/proto, product-area, config,
  styling, lint/tooling changes — even when the diff literally contains a watched
  table name like "canonical".
- **Treating a client event name as the warehouse gate key** — `cart:view` is
  `product_area='cart'` + `action_type='view'`, from
  `cdm/.../macros/action_mapping/`. A PETE key that contains "cart" and "view"
  is often `product_area='other'` / null `action_type` and never enters the
  gate. Mapping is required before HIGH+high.
- **Stopping at one emission site** — if other taps, pageloads, or platforms
  still emit the gated signal, removing one button is MEDIUM at most.
- **Replaying a patched mechanism** — if current `visits_fill` /
  `daily_visit_stats_fill` already use `ignore nulls`, do not HIGH+high the
  old pending-user → NULL `user_retailer_id` story unless this visit _never_
  gets an id, or `created_at` itself moves (read the retailers SQL).
- **Waiting for the XP/rollout PR to carry the flag.** If this diff introduces
  the identity/timing mechanism, HIGH+high belongs **here**. Authors skip XP
  PRs. "Not in production yet" is not a reason to post medium confidence.
- **Over-flagging population-only changes** — a change that only shifts _which_
  users enter a flow (e.g. excluding guests, an extra signup step, more tiles)
  without changing _when/whether_ identity attaches is MEDIUM at most, usually NONE.
- **Flagging a threshold number alone** without a concrete mechanism visible in
  the diff.
- **Collapsing to the "best" finding.** If a change plausibly hits more than one
  card, name all of them in "Downstream assets at risk" rather than picking one.

## Escape hatch

If none of the three cards' trigger surfaces plausibly match the change, the
result is **NONE**: state briefly which area the change touches and why it
doesn't reach a watched column (for your own reasoning, not posted), and post
no PR comment at all (not even a partial block). Do not manufacture risk
for out-of-scope changes to avoid an empty result — an MVP this narrow will
legitimately return NONE on most PRs, and NONE should be silent.

## Tests / eval

`tests/labeled_prs.md` holds the labeled PR set + methodology. `tests/high_confidence_backtest.md`
is the Aug 2026 production HIGH+high **blinded live-mode rerun** (2026-08-31).
Backtesting a labeled change uses **Backtest run mode** (above) to pin `cdm` /
`datascience` to the change's merge-time state so a later fix doesn't mask the
original behavior. Do **not** load `tests/` when _running_ the skill on a real
change — those files contain worked answers and would defeat the point.
