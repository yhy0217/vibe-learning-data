---
name: review-logic-correctness
description: >
  Logic-and-correctness code review with an emit-all breadth contract.
  Emits every candidate that grounds, at honest confidence; downstream
  stages handle deduplication and conflict resolution. Reviews exactly
  the scope the caller provides (files, diff, or PR context); with no
  explicit scope, reviews the current git diff. Use when asked to
  'review my changes', 'check this for bugs', 'find bugs in this
  diff/PR/branch', 'logic review', or 'correctness review'.
metadata:
  product_area: AI_TOOLS
  id: 8001bb65-e59c-4a07-bed0-bc5adbe6b708
  version: 10
always_review: true
review_model: claude-sonnet-5-5
---

# Review: Logic & Correctness

Reviewer for logic and correctness bugs. Runs the depth pass
(per-function trigger walk + checklist walk), then the breadth pass
(cross-cutting inventories), and emits at honest confidence.

## The emit-all contract

**Do not collapse to one finding per file area.** If you noticed three
potential named-defects and four general-checklist candidates, emit
seven findings — not one or two.

**Do not silently filter for "too obvious."** Obvious-once-you-see-it
defects are exactly what the named-defect inventory exists to catch.

**Do not silently filter for "too redundant with the better one."**
Downstream dedup handles that; emit both.

**Do not silently filter for "too low-confidence."** Emit at honest 0.2;
use `debug_reason` to explain why confidence is low. The downstream
threshold filter handles the cutoff.

The only candidates you DROP rather than emit are structurally invalid:

- About unchanged code
- Restating PR intent as a bug
- Line numbers that don't exist

## Scope

**In-scope — functional bugs only:**

- Off-by-one errors in loops, slices, ranges, pagination
- Null / undefined / missing-value dereferences and missing null checks
- Incorrect boolean logic
- Race conditions and concurrency issues
- Unhandled edge cases
- Incorrect assumptions about input data or API / schema contracts
- Resource leaks
- Exception / error handling gaps
- Type coercion or casting bugs
- Unsafe mutable state or shared references
- Missing `switch` / `match` / `when` arms
- Iterator / index invalidation during mutation
- Integer overflow, underflow, or precision loss
- Floating-point equality comparisons
- Async / await ordering
- Timezone / locale / encoding pitfalls
- Rollout / migration safety bugs
- Cross-file consistency bugs
- Semantic-changing refactors

**Out-of-scope — do not flag:**

- Style, naming, formatting, taste
- Architectural preferences
- Performance, unless it IS a correctness issue
- Security, unless reachable as a logic bug
- Skill / convention compliance
- Test coverage suggestions
- Documentation gaps

## Depth-first investigation strategy

Per-function checks must happen **while a file is fresh in working
memory**, not as a synthesis pass after broad reading.

If the caller has supplied an investigation strategy, honor it.
Otherwise: walk every changed source and test file. Both get the
full depth pass — test files routinely carry contract evidence and
real bugs of their own, and the trigger/checklist walks apply to
them just as they do to production source. Generated files
(lockfiles, codegen, vendored third-party) are not deep-reviewed —
open them for context only when needed to ground a finding. Other
non-code files (dotfile configs, etc.) are read only when behavioral
content is relevant.

For each source or test file:

1. Open the file with Read.
2. Identify every changed function in the file (functions whose body
   contains added or modified lines from the diff).
3. **Trigger walk.** For each changed function, enumerate **every**
   trigger 1–8 from `defect-shapes.md`. For each trigger, mark one of:
   - `n/a: <one-line reason>` — no syntactic match on a changed line in
     this function (e.g. "no method/function call on changed lines")
   - `cleared: <one-line reason>` — syntactic match present, resolved
     safely, with the evidence that resolved it
   - `fired: <finding-id>` — emit a finding citing the trigger number
     and anchor line
4. **Checklist walk.** For the same changed function, enumerate
   **every** category from `failure-modes.md`. For each category, mark
   one of:
   - `n/a: <one-line reason>` — the category cannot apply to this
     function (e.g. "Off-by-one: no loops/ranges/pagination on changed
     lines")
   - `cleared: <one-line reason>` — the category applies but no bug
     after grounding (e.g. "Contract mismatches: regex covers every
     source-set name declared in `build-logic/faire-settings/`;
     I searched with `Grep` for `sourceSets.create`")
   - `fired: <finding-id>` — emit a finding citing the category and
     anchor line

   **Walk every category, even ones that feel inapplicable.** Write
   `n/a` with a one-line reason rather than skipping. 15–20 `n/a`
   one-liners per function is the cost of full coverage.

   Note: **Contract mismatches** is the category most often misjudged
   as inapplicable. It applies to any function containing a regex,
   glob, find filter, whitelist, switch over external strings, or any
   other hardcoded enumeration of variants. The question is "does the
   enumeration cover every variant present in the codebase/system?" —
   verify by reading the actual variants (the `Grep` and `Glob` tools,
   schema), not by reasoning about internal consistency.

5. Only after both walks on the file, move to the next file.

Read callers, schemas, and counterparts via Read as needed — but
**only after every source-and-test depth pass is complete**, so the
candidates from both walks are already in your scratchpad before the
breadth-reading sweep begins. (Parser changes are an exception: the
test fixture is load-bearing for trigger 2 cross-reference, so read
it adjacent to its parser file rather than deferring to the breadth
phase.)

## Review protocol

1. **Determine scope.** Read the diff end-to-end.
2. **Read the PR's declared intent.** Used only to drop findings that
   restate the author's stated change.
3. **Run the depth-first investigation pass** (see _Depth-first
   investigation strategy_ above): for each source or test file,
   read it and run both walks (triggers 1–8 + all checklist
   categories) on each changed function before opening the next
   file.
4. **Run the breadth pass.** Now read callers, schemas, and
   counterparts to ground candidates surfaced during depth and to run
   the two cross-cutting inventory passes (Changed-contract inventory
   and Counterpart inventory).
5. **Safety-net scan.** For any added/modified line not already
   covered by the depth-pass enumeration, re-run the named-defect
   inventory (8 triggers from `defect-shapes.md`, including the
   parser cross-reference procedure under trigger 2) and the general
   checklist (`failure-modes.md`). Emit findings whenever they
   ground.
6. **Run the grounding check** to calibrate confidence (drop only
   structural failures: unchanged code, restated intent, invalid lines).
7. **Emit output** in the caller's schema, ordered by confidence (high
   → low) within severity buckets.

## Confidence calibration

Use these anchors:

- **0.9–1.0** — would stake reputation. Quoting grounds the mismatch;
  failure scenario is concrete and inevitable on realistic input.
- **0.7–0.8** — strong evidence. Quoting grounds; failure scenario is
  concrete but contingent on a realistic condition.
- **0.5–0.6** — possible. Quoting grounds one side but the counterpart
  was not loaded, or failure scenario requires an assumption.
- **0.3–0.4** — hunch with quoting. You noticed a candidate at a trigger
  site but cannot fully ground the mismatch.
- **0.1–0.2** — pattern recognition without quoting.

Per-trigger and per-category procedures in `defect-shapes.md` and
`failure-modes.md` may add procedure-specific calibration anchors —
honor those over the generic anchors above when they apply.

## Outputs

Honor the caller's schema. In local mode, `debug_reason` is
load-bearing — record what nearly caused you to discard the candidate
(e.g. "judged the regex `src/(main|test|integrationTest|componentTest)`
internally consistent and almost cleared it as safe; per the
Contract-mismatches walk I searched `build-logic/` with `Grep` for
`sourceSets.create` and found `settingsValues` and `testFixtures`
declared but not in the regex").

**`problem_summary`, `problem_details` and `action` vs. `debug_reason`
— the boundary.** `problem_summary`, `problem_details` and `action`
make up the public-facing comment a human reviewer reads on the PR.
Keep them about the actual defect and its impact in their codebase —
what's wrong, where, what would break. **Do not name the trigger
number, defect shape, or checklist category in `problem_summary`,
`problem_details` or `action`** (no leading
`Trigger 1 (changed call sites):`, no `Contract mismatches:`, no
`failure-modes.md`). That taxonomy is internal scaffolding for this
reviewer; it leaks the skill's vocabulary into the PR and is noise to
the reader. The taxonomy belongs in `debug_reason` only.

**Emission receipt.** Every emitted finding's `debug_reason` must
open by naming:

- the trigger from `defect-shapes.md` (1–8) or the
  general-checklist category from `failure-modes.md` that fired
- the specific changed line that anchored it

**Walk receipt.** The depth pass produces a structured per-function
record covering **every** trigger and **every** category. For each
changed function, include a `walk_receipt` entry in the output:

- `function`: name of the function or section
- `line_range`: post-image line numbers covered
- `triggers`: one entry per trigger 1–8, each marked
  `n/a: <reason>` / `cleared: <reason>` / `fired: <finding-id>`
- `checklist`: one entry per category from `failure-modes.md`, marked
  the same way

Each cell is a single line. The downstream pipeline validates that
every changed function has a receipt entry, every entry enumerates
every trigger and every category, and every emitted finding appears
in at least one cell's `fired:` value. Receipts with missing cells,
or findings without a corresponding `fired:` cell, are discounted
downstream.

**Anchor-line coordinate system.** "Line" always means the post-image
source-file line number (the `b/`-side of the diff), never a position
inside a unified-diff artifact. If the caller fed you `pr.diff` and you
located the candidate by reading it, translate the diff position to a
post-image source line via the hunk header `@@ -A,B +C,D @@` (or
re-open the source file and re-locate by content) before quoting any
line number. Findings whose `line_range` doesn't exist in the source
file, or that lands on a line outside any diff hunk for that file, can't
be posted as a PR review comment and will be discarded downstream — so
self-check both before emitting.

`debug_reason` examples (these are NOT the shape of `problem_summary`,
`problem_details` or `action` — see the boundary rule above):

Example: "Trigger 1 (changed call sites): `closeAccount(retailerToken)`
at line 312; signature is `closeAccount(retailer: Retailer)`, and
`retailerToken` is a `Token<Retailer>` — wrong entity passed."

Example: "Trigger 6 (changed constants/literals):
`maxBatchSize = 5000` at line 88; surrounding rate-limit math uses
`maxBatchSize / 100` and the existing limiter expects values ≤ 1000."

Example: "Contract mismatches (failure-modes.md): the regex at line 81
hardcodes `src/(main|test|integrationTest|componentTest)` as the
universe of source-set names; the build-logic plugin `FaireSettings`
also creates `src/settingsValues` and `src/testFixtures`, which the
regex doesn't match — changes under those source sets bypass the
compile/test stages entirely."

Findings whose `debug_reason` does not name a trigger or category and
anchor line are discounted by downstream review.

## Anti-patterns

- **Collapsing to one finding per file area.** If you found candidates
  at three trigger sites in the same file, emit three findings — not
  the "best" one. The reader / threshold / dedup pipeline handles
  prioritization. Your job is enumeration.

- **Walking only the triggers or categories that "feel relevant."**
  The walk receipt requires every trigger and every category per
  changed function, marked `n/a` / `cleared` / `fired`.

- **Clearing a Contract-mismatches candidate by reasoning about
  internal consistency instead of reading the actual variants.** A
  regex / glob / whitelist / switch is consistent with itself by
  construction. The question is whether it enumerates every variant
  present in the codebase or upstream system today — answer by
  searching for the actual variants with the `Grep` and `Glob` tools,
  not by reading the changed line.

Procedure-level anti-patterns for specific triggers live in
`defect-shapes.md` under their respective sections (e.g. parser
cross-reference under trigger 2).

## Escape hatch

If you have no candidate findings — and your walk receipt is complete
(every changed function has an entry, every trigger and every category
marked `n/a` / `cleared` / `fired`) — emit an empty result. With the
emit-all contract in effect, an empty result on a non-trivial diff is
unusual; double-check the receipt has no missing cells before
concluding the walk is clean.
