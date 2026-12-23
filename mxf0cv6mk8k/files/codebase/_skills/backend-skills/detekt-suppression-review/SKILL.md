---
name: detekt-suppression-review
description: >
  Use when reviewing, auditing, or checking `@Suppress` / `@SuppressWarnings`
  annotations or `detekt-baseline.xml` changes in a Faire/backend Kotlin PR
  (trigger phrases: "review suppressions", "check @Suppress", "audit baseline",
  "are these suppressions justified"). Determines whether each new suppression
  naming a Detekt rule — including use-site `@...:Suppress` (`file`, `param`,
  `get`, `set`, `property`, `field`, `receiver`) and new `<ID>` baseline entries
  — is justified or should instead be fixed, narrowed, or flagged as hiding a
  real hazard. Not for reporting violations (Detekt does that) or fixing them
  (use `fix-detekt`).
paths:
  - detekt.yaml
  - faire.detekt.yaml
  - "**/detekt-baseline.xml"
metadata:
  id: 34c1a568-7ac3-4329-870a-a8c2f3c90204
  version: 6
  product_area: AI_TOOLS
content_review_triggers:
  - "(?m)^\\+.*@(?:[a-z]+:)?(?:\\w+\\.)*Suppress(?:Warnings)?\\s*\\("
  - "(?m)^\\+\\s*<ID>[A-Za-z]+:"
scope_filter:
  paths:
    - "**/*.kt"
    - "**/*.kts"
    - "**/detekt-baseline.xml"
---

# Detekt suppression review

Detekt already reports rule violations in CI; this skill never duplicates that.
A **suppression** is different: once it lands, Detekt stops reporting that code
— including every future violation inside the suppression's scope — so review
is the only remaining gate. Judge whether each **newly added** suppression is
justified, and flag the ones that are not.

## Scope

Only suppressions the PR **adds** on `+` lines:

- `@Suppress(...)` / `@SuppressWarnings(...)` whose arguments name a Detekt
  rule (e.g. `"TooGenericExceptionCaught"`, `"detekt:LongMethod"`,
  `"detekt.MagicNumber"`, `"MustUseFaireClock"`), on a declaration,
  expression, or a use-site target (`@file:`, `@param:`, `@get:`, `@set:`,
  `@setparam:`, `@property:`, `@field:`, `@receiver:`, `@delegate:`).
- New `<ID>RuleName:…</ID>` entries in a project's
  `detekt-baseline.xml`.

A Detekt rule is one configured in `detekt.yaml` at the repo root (built-in
and public Faire rules) or `faire.detekt.yaml` at the repo root (internal
Faire rules implemented in `detekt-rules/`), or any id prefixed `detekt:` /
`detekt.`. Read those files at those paths when you are unsure whether an id
is a Detekt rule or what it guards. Classify each id in this order:

1. Prefixed `detekt:` / `detekt.`, or listed in either file → Detekt rule.
2. A compiler warning (SCREAMING_SNAKE_CASE) or an IntelliJ inspection id
   (`unused`, `SpellCheckingInspection`, any id starting lowercase or ending
   in `Inspection`) → out of scope, emit nothing.
3. Any other PascalCase id missing from both files, or when neither file is
   readable → probable Detekt rule: apply the three judgment questions and
   prefix the finding with "Rule identity unconfirmed (not found in
   detekt.yaml or faire.detekt.yaml)" so the reviewer can verify.

Out of scope — emit nothing for these:

- **Kotlin compiler warnings and IDE inspections**, which share the
  annotation: SCREAMING_SNAKE compiler ids (`UNCHECKED_CAST`, `DEPRECATION`,
  `UNUSED_PARAMETER`, `NOTHING_TO_INLINE`) and IntelliJ inspection ids
  (`unused`, `SpellCheckingInspection`). When an annotation mixes both kinds,
  review only the Detekt ids.
- Suppressions that already existed and were only moved or re-indented (same
  annotation and rule on a line the diff merely relocated).
- Removed suppressions and removed baseline entries — those are good.
- Detekt violations with no suppression. Detekt reports them.

## How to judge a suppression

A comment only counts as a written reason if it explains why the rule does
not fit this specific code. A comment that restates the rule name or
asserts a constraint the code does not actually have does not justify the
suppression — treat it as no comment.

For each new suppression, read the code it covers and answer three questions.
A finding needs at least one grounded "yes".

1. **Could the code simply satisfy the rule?** Is there a straightforward fix
   the author skipped — catch the specific exception type instead of
   `Exception`, replace `!!` with a null check or `requireNotNull` with a
   message, name the magic number, use a `when` instead of multiple returns,
   split the one long method the diff just wrote? When the diff _introduces_
   the violating code and the fix is local and small, the suppression is not
   justified. Name the concrete fix.
2. **Is the scope broader than the violation?** `@file:Suppress`, a
   class-level `@Suppress`, or a multi-rule list covering one violation
   silences the rule for all current and future code in that scope. Recommend
   moving it to the narrowest declaration or expression that actually
   violates.
3. **Is the rule catching a real hazard here?** Rules in the `potential-bugs`,
   `exceptions`, and `coroutines` sets, and most rules in `faire.detekt.yaml`,
   encode correctness or safety invariants. Suppressing `SwallowedException`,
   `TooGenericExceptionCaught`, `UnsafeCallOnNullableType`, `UnsafeCast`,
   `GlobalCoroutineUsage`, `InjectDispatcher`, or a Faire rule such as
   `MustUseFaireClock`, `ThreadSleepShouldBeReplacedWithClock`,
   `DoNotCallGrpcCallExecuteBlockingDirectly`, or
   `EntityClassMustHaveVersionOrBeImmutable` on the code that exhibits the
   hazard hides a defect. Describe the hazard in _this_ code (what gets
   swallowed, what can be null, what blocks, which clock tests cannot
   control), not the rule's documentation.

### What makes a suppression justified (not a finding)

- The rule plainly does not fit the case, and a comment or the context shows
  why (e.g. `TooGenericExceptionCaught` at a top-level job boundary that logs
  and re-throws or records the failure; `LongParameterList` on an `@Inject`
  constructor of collaborators; `MagicNumber` in a table of protocol
  constants).
- Generated or framework-mandated shapes the author cannot change (a required
  override signature, a proto or serializer field layout).
- A narrow suppression with a written reason that holds up when you read the
  code.
- Baseline regeneration (`scripts/detekt/regenerate_baselines.py`) that only
  reorders or re-keys existing entries for code the PR did not write, e.g.
  after a package or file move. Flag a baseline entry only when it baselines
  a violation in code this PR added or rewrote — that is a suppression with
  no visible annotation, and the fix is to satisfy the rule in the new code.
  Cut the `<ID>` at its first two `:` characters, whatever surrounds them,
  and never cut again: `RuleName` | `FileName.kt` basename (not a repo path) |
  opaque signature. The signature often contains more colons, spaced or not,
  from Kotlin syntax. Examples:
  `LargeClass` | `SamuraiTaskActionTest.kt` | `SamuraiTaskActionTest`;
  `DoNotUseInstallOnceModule` | `ScyllaDbModule.kt` |
  `ScyllaDbModule : InstallOnceModule`;
  `BanLegacyTypedCriteriaQueries` | `EntityQueries.kt` |
  `EntityQueries$override fun findByIds: List<T>`.
  Then check each added `<ID>` in this order and stop at the first match:
  1. **Rekey — skip.** The baseline diff also removes an `<ID>` with the same
     rule and signature (only the basename or ordering changed, e.g. a file
     rename or regeneration).
  2. **Unmappable — flag.** The ID has fewer than two `:` characters, so it cannot be
     mapped to a file. Medium severity, confidence 0.6, `problem_summary`:
     "Baseline entry `<ID>` could not be mapped to a file or declaration.",
     `problem_details`: "The ID has fewer than two `:` separators, so its
     rule and signature cannot be matched to changed code.", `action`:
     "Verify it does not cover new code."
  3. **New code — flag.** A changed `.kt`/`.kts` file has that basename and
     its added (`+`) source lines contain the declaration named in the
     signature or otherwise introduce the violation. Search Kotlin source
     hunks only, never the baseline XML itself, whose `+` rows always contain
     the declaration.
  4. **Otherwise — skip.** No changed Kotlin file matches, or the declaration
     is untouched; the entry covers pre-existing code.

A missing justification comment is not a finding by itself; it lowers your bar
for questions 1–3, it does not replace them.

## Writing the finding

- Anchor on the `+` line holding the suppression (or the baseline `<ID>`).
- Lead `problem_summary` with the code-level consequence, not with Detekt:
  what the suppression lets through in this code, or what it will keep hiding
  as the scope grows. Put the concrete alternative (the local fix, the
  narrower placement, or the hazard the author must handle) in `action`.
  Never make the finding's point "Detekt/CI would fail" or "suppressions are
  discouraged" — the finding must stand on the observed code.
- Put the evidence the author needs to verify the claim in `problem_details`:
  the suppression's scope (line, function, class or file) and the code it
  covers that shows the consequence. Do not repeat `problem_summary` there.
- One finding per suppression; group several identical suppressions in one
  file into one finding that cites each line.
- **Severity:** a suppression hiding a real hazard (question 3) → high. A
  file- or class-wide suppression (question 2) → medium. A trivially avoidable
  suppression of a style or complexity rule (question 1 only) → low. Omit
  anything below 0.5 confidence.

## Outputs

- **Orchestrator (JSON):** `file_path`, `line_range`, `problem_summary`,
  `problem_details`, `action`, `confidence` (0–1), `severity` (0–1).
- **Standalone:** per finding — severity, `path:line`, the suppression, why it
  is not justified, and the fix; end with a summary. **No findings is a valid
  result** — most suppressions a careful author adds are fine.

**Summary line:** e.g.
`**Summary.** 1 high, 1 low. Rules: SwallowedException (hazard), MagicNumber (avoidable).`
