---
name: agentic-testing-check
description: >
  Grades whether a PR needs agentic testing — only when existing tests
  cannot cover it — and stamps a hidden search marker on those candidates.
  Called by agentic-testing-check-frontend, agentic-testing-check-android,
  and agentic-testing-check-ios. Use when one of those repo skills runs.
include_summary: true
hidden: true
metadata:
  product_area: AI_TOOLS
  id: 8135ee8f-9b9d-4b40-b125-934bc75c3985
  version: 10
---

# Agentic Testing Check

Flag a PR for agentic (live-browser) testing only when it's not easily
tested elsewhere. The calling repo skill supplies the path triggers and
available signal sources, and may override `MIN_INSUFFICIENT_TIERS`
(Rule 1).

Both rules below use the same four fields: **Applies to** (what feeds it),
**Rule** (the condition that decides it), **Excludes** (what doesn't count,
even though it might look like it should), **Outcome** (the value it
produces).

## How it runs, in order

1. Run `classify-pr-risk-<repo>` when available; retain its JSON.
2. Determine `cuj_impact`: trust a hit already in step 1's JSON. If it
   says no hit, or you have no JSON, consult `cuj-definition` directly —
   don't re-derive its decision tree or invent a CUJ list. If you can't
   reach it (e.g. Notion is unreachable), `cuj_impact` is `unknown`, not
   `no`.
3. Get `levels` (`unit`/`visual`/`e2e`, each a `score` + `reason`).
   Before nested-deriving anything, check the artifact directory (the
   same directory as the pre-staged `pr.diff`/`changed_lines.json` this
   run already gave you) for `test_coverage.json`. If it exists, its
   `schema_version` is one you recognize, and its `commit_sha` matches
   the commit under review, read `levels` straight from it —
   `test-coverage-check`'s own direct run already computed this over the
   same diff, so re-deriving it is pure waste. Only fall back to a full
   nested read of `skills/test-coverage-check/SKILL.md` (its own
   Findings/summary contract still doesn't apply here) when no such file
   exists yet, it's for a different commit, or its schema is unrecognized
   — `test-coverage-check` may not have run yet (the two skills run in
   parallel with no ordering guarantee) or may not be triggered for this
   diff at all. See Rule 1 below for evaluating a nested derivation
   lazily instead of exhaustively.
4. Evaluate **Rule 2**, **Rule 1**, and **Decision** (all defined below).
   Always evaluate all three — never skip one because another already
   resolved the outcome. (This is about the three rules, not the three
   tiers inside Rule 1 — see Rule 1's own lazy-evaluation note.)

A signal missing from the available-skills list defaults to its neutral
value (`cuj_impact: no`, every `levels.<tier>.score: n_a`) instead of
skipping the step — neutral values never satisfy either rule.

## Reuse the diff — never re-derive it

Steps 1–3 share the diff/changed-files context the caller already
established. Don't re-fetch or re-confirm it via `git diff`, `git log`,
`gh pr diff`, or similar — reuse it. Missing context is a caller bug:
say so in `reasoning`, don't work around it with your own git calls.

## Rule 2 — `functionality_change`

- **Applies to:** step 2's `cuj_impact` value, the diff's actual content,
  and the PR's labels — the `labels` array in `pr_summary.json`, in the
  same artifact directory as `pr.diff`. Read that file; don't fetch labels
  with `gh`. A missing or unreadable file, or one without a `labels`
  array, means no labels (a local run has no PR).
- **Rule:** `yes` when either holds:
  - the change **modifies functionality within** a canonical CUJ (Discover
    Products, Place an Order, Sign in/up, Get Paid, etc.) — it changes
    what a user can do or how the journey behaves. `cuj_impact: yes` from
    step 2 means the diff touches CUJ-owned code; it is necessary but not
    sufficient. Confirm behavior actually changed by reading the diff
    itself, not just the file path or route.
  - the PR carries the label `type: bug` (exact, case-sensitive) and the
    diff **fixes a bug with UI implications** — it changes what a user
    sees or can do on a user-facing screen (rendered output, interaction,
    navigation, or the data a screen shows), in a CUJ or not. The label
    alone is not enough; confirm the UI implication by reading the diff.
- **Excludes:** a change that touches a CUJ file or route but leaves
  behavior identical does not qualify. Most often this is a pure
  visual/style edit — a color, spacing, or like-for-like icon swap, a
  copy edit with the same meaning — that renders differently without
  changing what the user can do or how the flow proceeds. It still
  counts when the visual change itself carries behavioral meaning (a
  disabled-looking control becoming enabled-looking, a new state
  indicator gating the next step): the exclusion is for cosmetic parity,
  not for "is a color/style change" as a category. `cuj_impact: unknown`
  still does not satisfy this rule on its own — an unresolved CUJ check
  is not evidence of a hit. A `type: bug` PR whose diff has no UI
  implications — tests only, types, config, build or generated files,
  translation-only copy, server-only or tooling code — does not qualify
  either.
- **Outcome:** `yes` / `no` — cite the specific behavior that changed and
  say whether it qualified as a CUJ change or a `type: bug` fix with UI
  implications. For a `no` on a diff that does touch a CUJ, say plainly
  that nothing behavioral changed there — not just that `cuj_impact` was
  `no`. For a `no` on a `type: bug` PR, say plainly that the diff has no
  UI implications.

## Rule 1 — `coverage_gap` is yes once enough tiers are insufficient

- **Applies to:** step 3's `levels` object — evaluated on every run,
  regardless of Rule 2's outcome.
- **Rule:** count how many of `levels.unit.score`, `levels.visual.score`,
  `levels.e2e.score` are `insufficient`. `coverage_gap` is `yes` when
  that count is at least this gate's own threshold:

  > **`MIN_INSUFFICIENT_TIERS = 1`** (out of 3, current default). Two
  > named modes in practice: `1` = **ANY** tier insufficient escalates
  > (current default); `2` = **AT LEAST 2** tiers must be insufficient at
  > once. `3` (all tiers) is also valid but rarely useful.
  >
  > When the calling repo skill states its own `MIN_INSUFFICIENT_TIERS`,
  > use that value instead of the default, and name the threshold you
  > applied in `reasoning`.

- **When nested-deriving `levels` yourself** (step 3's fallback path —
  never applies when you read `test_coverage.json` directly), evaluate
  tiers lazily, not exhaustively: this nested derivation is the most
  expensive part of this skill's run, since it means re-reading whichever
  testing-convention skill each tier delegates to. Stop the moment the
  threshold question is settled instead of deriving all three "for
  completeness":
  - Stop with `yes` the moment the running insufficient count reaches
    `MIN_INSUFFICIENT_TIERS`.
  - Stop with `no` once the tiers left to evaluate can't reach the
    threshold even if every one of them turned out insufficient.
  - Otherwise keep going. Never fabricate a score/reason for a tier you
    stopped short of — only cite tiers you actually evaluated.
- **Excludes:** a tier graded `sufficient` or `n_a` never contributes.
  There is no separate "structurally unblockable" category anymore —
  `insufficient` covers missing, stale, and unblockable-by-mock cases
  alike. At the default threshold, a single insufficient tier is enough
  on its own — commonly `e2e`, since real gaps concentrate there
  precisely because it's the tier hardest to mock or write. A caller
  that raises the threshold to `2` trades that away for fewer,
  more-confident escalations: a PR with exactly one weak tier no longer
  fires `coverage_gap` unless a second tier is also insufficient.
- **Outcome:** `yes` / `no` — `no` when the insufficient count doesn't
  reach the threshold. When `yes`, name the specific tier(s) that were
  `insufficient` and cite their `reason` text from `test-coverage-check`'s
  `levels` object — e.g. "escalating to agentic testing because unit
  coverage is insufficient: no test pins the new branch" — never just
  restate the boolean. Same for a `no`: cite what each _evaluated_ tier
  actually graded, not just the boolean — real evidence either way, since
  this rule is always evaluated (a tier legitimately skipped by lazy
  evaluation isn't evidence to cite, only tiers you actually graded are).

## Decision

- **Applies to:** rule 1 and rule 2's outcomes.
- **Rule:** `is_agentic_testing_candidate` is `true` only when **both**
  rules are `yes`.
- **Excludes:** a real coverage gap in code nothing customer-facing depends
  on (rule 2 fails) is not a reason to run a live UI test; a functionality
  change that existing tests already cover (rule 1 fails) is not either.
- **Outcome:** `true` / `false`. No further ranking — with both rules
  required, a candidate is always "both fired," so a severity count on top
  of the boolean would just restate it.

```json
{
  "is_agentic_testing_candidate": true,
  "reasoning": "<one sentence per rule, citing its real evidence — both rules are always evaluated, so never write 'not evaluated' or 'skipped' for either one>",
  "signals": {
    "coverage_gap": "yes|no",
    "functionality_change": "yes|no"
  }
}
```

## Summary

Only for a candidate (`is_agentic_testing_candidate: true` — both rules
held), emit a top-level `summary` that is **exactly** this one line —
nothing else, no visible note or evidence. Keep `"findings": []`. This
skill is `hidden: true`, so Faire Review hides the line on the PR; do not
wrap it yourself. It lets candidates be filtered in search without opening
the run: this skill's own `metadata.version`, the `MIN_INSUFFICIENT_TIERS`
value Rule 1 applied, then a reason capped at **50 words** — trimmed from
the same `reasoning` evidence in the Decision step, not a fresh sentence.
The `min=<N>;` prefix is never trimmed and doesn't count toward the 50
words. Put nothing between `v<version>` and the colon: the PR Bot parses
`agentic-testing-candidate v<version>:` followed by a space to label the
PR.

```json
{
  "summary": "agentic-testing-candidate v<version>: min=<MIN_INSUFFICIENT_TIERS>; <reason, up to 50 words>",
  "findings": []
}
```

Examples:

- `agentic-testing-candidate v10: min=1; e2e coverage insufficient — checkout CUJ spec is stale and doesn't assert the new discount branch`
- `agentic-testing-candidate v10: min=1; type: bug fix changes the empty-cart state shoppers see, and unit coverage is insufficient — no test pins it`

When not a candidate, omit `summary` and emit `"findings": []`.
