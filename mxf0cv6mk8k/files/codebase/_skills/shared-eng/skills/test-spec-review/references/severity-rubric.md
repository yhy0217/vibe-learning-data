# Severity Rubric

Use this when synthesizing findings in Step 5b and writing action items in Step 6.

## Severity definitions

| Severity         | Meaning                                                                        | Include in published output?                   |
| ---------------- | ------------------------------------------------------------------------------ | ---------------------------------------------- |
| 🟡 Follow-up     | Spec is incomplete, unclear, or has unavailable context; state the next action | Yes — if actionable before or during the party |
| ❓ Clarification | Ambiguous whether covered; need author input                                   | Yes — one line max; do not also flag as 🟡     |
| 🔵 Nice-to-have  | Present but improvable; not blocking                                           | No — internal only                             |

## Actionability gate

Before publishing a bullet, ask: **Does this give the author a concrete action that
improves testability, coverage, or review confidence?**

- **Yes** → include as 🟡
- **No, but helpful** → omit unless user asked for verbose output
- **Unclear** → ❓ one line, not a paragraph

## Downgrade or omit these patterns

| Finding                                                                      | Default treatment                                             |
| ---------------------------------------------------------------------------- | ------------------------------------------------------------- |
| XP/launch date timing mismatch                                               | ❓ one line, or omit if eng spec explains pre-launch testing  |
| Missing entity tokens (brand/retailer/order)                                 | Omit — see Setup omit rules below                             |
| Mobile build link when platform is out of scope per eng spec                 | Omit                                                          |
| Mobile build link when platform is in test plan but out of scope in eng spec | ❓ one line                                                   |
| TBD in setup for a flow **not** in the test plan                             | Omit                                                          |
| TBD in setup for a flow **in** the test plan                                 | 🟡 request concrete setup or owner                            |
| Codebase flag found but feature works without mentioning it in setup         | 🟡 only if flag is required to reproduce the feature          |
| Analytics/logging gap for non-XP UI tweak                                    | 🟡 at most; omit if party is time-constrained                 |
| Missing boolean setting value or how-to-set (name documented)                | Omit — see Setup omit rules below                             |
| XP assignment / bucketing test account setup                                 | Omit — standard staging practice when experiment key is named |
| Specific mobile viewport widths for mweb testing                             | Omit — testers know standard mweb viewports                   |

## Setup omit rules

Apply during Step 5 verification and Step 5b synthesis. Do **not** flag these as gaps.

### Boolean feature toggles

When a spec names a standard boolean setting (e.g., `ENABLE_FEATURE_X`), that is
sufficient — do not require `= true`/`false` or document Faire Dev Tools / admin paths.
Testers know how to set flags. Still flag when a required setting **name** is missing
entirely, or when setup says only "enable the feature" without the actual setting name.
For non-boolean settings, values are still required.

### Entity tokens

Brand tokens, retailer tokens, order tokens, product tokens, and other entity
identifiers are intentionally omitted from specs because they are created dynamically
via data seeder on the day of testing (especially on New Staging, where data is wiped
weekly). Never flag the absence of specific token values.

## Scope-aware mobile rules

- If eng spec or Test Spec Scope explicitly excludes iOS or Android → do **not** flag
  TestFlight/APK for that platform.
- If the test plan lists mobile flows but scope/eng spec excludes that platform → ❓
  clarifier, not a follow-up.

## Deduplication

One gap → one bullet. Do not repeat the same gap as Follow-up + Question + Action
Item. Merge related gaps when they share one fix (e.g. "add experiment key and
control-arm cases" → two bullets max, not six).

## Priority order (when trimming to ≤12 bullets)

1. 🟡 setup/credentials/TBD for in-scope flows
2. 🟡 missing test cases for core happy path or XP bucketing
3. 🟡 experiment keys, control arm, flag-off behavior
4. 🟡 platform/viewport gaps for in-scope UI changes
5. 🟡 inaccessible source artifacts or ❓ ambiguous scope/timing questions
