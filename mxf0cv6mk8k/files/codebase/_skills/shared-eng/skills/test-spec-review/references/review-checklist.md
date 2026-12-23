# Test Spec Review Checklist

This is the authoritative rubric used during Step 5 of the review. Work through each
section in order. Every ✅ is a pass; every confirmed gap generates a 🟡 follow-up.

**Publishing rule:** The checklist drives **internal** verification. Only synthesized
action items (Step 5b) appear in the Notion comment — not per-section write-ups. Apply
the actionability gate in `references/severity-rubric.md` before publishing any finding.
🔵 items never appear in published output.

---

## Section 1: Feature Summary

| Check                                   | Pass Criteria                                                           | Severity if Missing |
| --------------------------------------- | ----------------------------------------------------------------------- | ------------------- |
| Describes the change, not just the name | Summary explains WHAT is changing and WHY, not just "this is a feature" | 🟡                  |
| States who is affected                  | Explicitly calls out user type (brands, retailers, admins, all users)   | 🟡                  |
| States which platforms are affected     | Web, mweb, iOS, Android, admin — at least mentioned                     | 🟡                  |
| Experiment flag named (if XP)           | If this is an A/B test, the experiment flag/key name is stated          | 🟡                  |
| Links to PRD or eng spec                | At least one reference document is linked                               | 🟡                  |
| Scope of change is honest               | Doesn't overstate or understate what's changing vs. the eng spec        | 🟡                  |

**Auto-fail signals:**

- Feature summary is the default template placeholder text
- Summary describes what the feature does generally, not what THIS CHANGE does
- No mention of user impact

---

## Section 2: Test Spec Scope

| Check                              | Pass Criteria                                                     | Severity if Missing |
| ---------------------------------- | ----------------------------------------------------------------- | ------------------- |
| Platforms in scope listed          | All affected platforms explicitly listed                          | 🟡                  |
| Platforms out of scope listed      | Platforms NOT being tested are explicitly excluded                | 🟡                  |
| User types in scope listed         | Which users will see/use this feature                             | 🟡                  |
| User types out of scope            | Which users are excluded (e.g., "admins only, not retailers")     | 🟡                  |
| In-scope feature changes           | Specific changes being tested are listed                          | 🟡                  |
| Out-of-scope callouts              | Things that could be confused as in-scope are explicitly excluded | 🟡                  |
| Dependencies on other features     | Other features/experiments that interact are mentioned            | 🟡                  |
| Known risks or unknowns called out | Anything the author is uncertain about is flagged                 | 🔵                  |

**Auto-fail signals:**

- Scope section is empty or just says "TBD"
- Platforms listed in scope don't match platforms with test cases
- Out-of-scope is empty for a feature that has obvious exclusions

---

## Section 3: Test Setup

### 3a. Settings

| Check                            | Pass Criteria                                                                   | Severity if Missing |
| -------------------------------- | ------------------------------------------------------------------------------- | ------------------- |
| All required settings listed     | Every setting needed to reproduce the feature state is listed                   | 🟡                  |
| Settings have exact names        | Not "enable the feature" — actual setting name (e.g., `ENABLE_BRAND_FEATURE_X`) | 🟡                  |
| Non-boolean settings have values | For non-boolean settings, the value to set is specified                         | 🟡                  |
| How to set non-standard settings | For complex or non-obvious settings, method stated (admin path, CLI, etc.)      | 🟡                  |
| Setting dependencies noted       | "Must enable A before B" or "A and B conflict"                                  | ✅                  |
| Settings with time delays noted  | "Allow 10 minutes after enabling before testing"                                | ✅                  |
| Setup guide linked (if complex)  | For complex setups, a link to existing documentation is provided                | ✅                  |

See **Setup omit rules** in `references/severity-rubric.md` for boolean toggles and
entity tokens — do not flag missing values/how-to-set when a setting name is documented.

### 3b. Credentials and Accounts

| Check                            | Pass Criteria                                                                                                    | Severity if Missing |
| -------------------------------- | ---------------------------------------------------------------------------------------------------------------- | ------------------- |
| Required user types specified    | All user types needed to test (e.g., brand, retailer, admin) are listed                                          | 🟡                  |
| Special user requirements noted  | If a test needs a specific type of user (e.g., Insider brand, Faire Direct retailer), that requirement is stated | 🟡                  |
| Admin access noted (if needed)   | States if admin access is required and which admin role                                                          | 🟡                  |
| Fresh account needed?            | Explicitly states if a brand-new account is needed (vs. existing)                                                | 🟡                  |
| Multiple account types specified | If different user types need different accounts, all are listed                                                  | 🟡                  |

### 3c. Mobile Setup (for iOS/Android specs)

| Check                               | Pass Criteria                                    | Severity if Missing |
| ----------------------------------- | ------------------------------------------------ | ------------------- |
| TestFlight link provided (iOS)      | Specific TestFlight build URL or build number    | 🟡                  |
| Android APK link provided (Android) | Specific APK download link or build identifier   | 🟡                  |
| Build version noted                 | Version number so testers are on the right build | 🟡                  |

### 3d. Pre-testing Tasks

| Check                       | Pass Criteria                                                                       | Severity if Missing |
| --------------------------- | ----------------------------------------------------------------------------------- | ------------------- |
| Background job tasks listed | Any tasks that must be run before testing (e.g., task runner commands)              | 🟡                  |
| Data seeding steps listed   | Any data setup required (e.g., "create a brand with X products")                    | 🟡                  |
| State setup steps listed    | Any account state changes needed before testing (e.g., "complete onboarding first") | 🟡                  |

---

## Section 4: Prompts Table

| Check                               | Pass Criteria                                                         | Severity if Missing |
| ----------------------------------- | --------------------------------------------------------------------- | ------------------- |
| Prompt table exists                 | The spec includes a prompt checklist/table                            | 🟡                  |
| All rows checked or N/A             | Every prompt row is either checked (addressed) or marked out of scope | 🟡                  |
| Unchecked rows have test cases      | Any checked prompt row maps to ≥1 test case in the test plan          | 🟡                  |
| The 12 mandatory categories covered | See categories below                                                  | varies              |

### Mandatory Prompt Category Coverage

Check that the following 12 categories each have ≥1 test case. Mark 🟡 for each
missing category:

1. **Happy path / feature works as expected** — core success scenario
2. **Users who should NOT see the feature** — exclusion, flag-off, holdout
3. **Edge cases** — boundary values, empty states, large data sets
4. **Error / failure states** — API failures, validation errors, network issues
5. **Interactions with other features** — adjacent features, concurrent experiments
6. **Platform coverage** — all in-scope platforms have test cases
7. **Viewport / responsive behavior** — if UI changed: mobile viewport tested
8. **User type coverage** — all in-scope user personas have test cases
9. **Experiment cases** — control arm AND all treatment arms (if XP)
10. **Logging and analytics** — events fire when expected
11. **Rollout / flag behavior** — gradual rollout, flag states
12. **Non-functional** — performance, accessibility, SEO (as relevant)

---

## Section 5: Test Plan

### 5a. Test Case Quality

| Check                             | Pass Criteria                                            | Severity if Missing |
| --------------------------------- | -------------------------------------------------------- | ------------------- |
| Test cases have clear titles      | Title describes what is being tested, not just the area  | 🟡                  |
| Steps are numbered and actionable | Each test case has sequential, executable steps          | 🟡                  |
| Expected result is stated         | Each test case says what the expected outcome is         | 🟡                  |
| Test cases are not duplicated     | No two test cases test exactly the same thing            | 🔵                  |
| Steps are self-contained          | A tester could follow the steps without extra context    | 🟡                  |
| Steps reference correct setup     | Test cases point back to setup section for prerequisites | 🔵                  |

### 5b. Coverage by Test Case Type

For each type below, verify at least one test case exists. Flag 🟡 for missing types
that are relevant to this feature.

**Functional test cases:**

- [ ] Core happy path (the main thing the feature does)
- [ ] All user-facing actions (every button, form submission, navigation step)
- [ ] All entry points to the feature (how can a user reach this?)
- [ ] All exit points from the feature (what happens after?)

**Control and treatment cases (for experiments):**

- [ ] Control arm / holdout behavior
- [ ] Treatment arm(s) — one test case set per variant
- [ ] Exposure event fires correctly
- [ ] Users not in experiment see correct baseline

**User type cases:**

- [ ] Each user type listed in scope has dedicated test cases
- [ ] New user vs. returning user distinction (for flows that differ)
- [ ] Admin perspective (if admins are involved)

**Platform and viewport cases:**

- [ ] Each platform listed in scope has ≥1 test case
- [ ] Mobile viewport test (if web UI changed)
- [ ] Tablet viewport test (if applicable)
- [ ] iPad viewport test (if applicable)

**Negative and edge cases:**

- [ ] What happens when required data is missing?
- [ ] What happens at boundary conditions (exactly at limits)?
- [ ] What happens when the user performs an unexpected action (e.g., double-clicks)?
- [ ] What happens when the network is slow or fails?
- [ ] Empty state (user has no data / first time seeing the feature)
- [ ] Error state (something went wrong — is the error message useful?)
- [ ] Flow interruptions (e.g., user changes tabs mid-flow, navigates away and back)

**Interaction cases:**

- [ ] Does this feature interact with any ongoing experiments? If so, are those
      combinations tested?
- [ ] Does this feature interact with adjacent features (e.g., cart + recommendations,
      PDP + MSRP badge)?
- [ ] What happens when a related feature is disabled while this one is enabled?

**Logging / analytics cases:**

- [ ] Key user actions fire the expected analytics events
- [ ] Experiment exposure event fires for XP features
- [ ] Error states are logged (not just silently fail)
- [ ] Conversion/completion events fire when user completes the flow

**Non-functional cases:**

- [ ] Performance: does the feature load within acceptable time? (LCP, CLS if
      applicable)
- [ ] Accessibility: keyboard navigable, screen-reader compatible (if UI change)
- [ ] SEO: correct metadata, canonical URLs (if public-facing page changes)
- [ ] Localization: text and currency render correctly in all supported languages
      and regions (if internationalized feature)

---

## Section 6: Feature-Type-Specific Checklists

Load the relevant sub-checklist based on the feature type inferred from the spec.

### 6a. Experiment (XP) Features

Required in addition to general checklist:

- [ ] Experiment flag key/name stated in setup
- [ ] Control arm test cases present
- [ ] All treatment variant test cases present
- [ ] Exposure event named and validated
- [ ] Metric-driving actions tested (what moves the experiment's primary metric?)
- [ ] "Experiment fully off" state tested
- [ ] Traffic allocation / rollout percentage noted
- [ ] Mutually exclusive experiment interactions checked

### 6b. UI / Visual Changes

- [ ] Before/after screenshots or Figma links referenced for key test cases
- [ ] Responsive breakpoints tested (at minimum: 375px mobile, 768px tablet, 1440px desktop)
- [ ] Empty states rendered correctly
- [ ] Loading states (skeleton screens, spinners) tested
- [ ] Error states styled correctly
- [ ] Animation/transition behavior (if animated) tested
- [ ] Accessibility: focus states, ARIA labels, color contrast

### 6c. Financial / Payment Features

- [ ] Happy path payment
- [ ] Payment failure scenarios (card declined, insufficient credit, etc.)
- [ ] Boundary conditions (exactly at credit limit, minimum order value, etc.)
- [ ] Idempotency (retrying the action doesn't create duplicate records)
- [ ] Refund / reversal cases
- [ ] Correct fee/interest/terms calculations

### 6d. Email / Notification Features

- [ ] Email sends correctly (with correct content and recipient)
- [ ] Email does NOT send to excluded users
- [ ] Email links work (CTAs, unsubscribe)
- [ ] Push notification appears (for mobile)
- [ ] Notification dismissed / interacted with behavior

### 6e. Mobile (iOS/Android) Features

- [ ] TestFlight / APK build specified
- [ ] Both iOS and Android covered (or explicit callout that one is out of scope)
- [ ] Deep link behavior (if app routes via deep link)
- [ ] App backgrounded mid-flow
- [ ] App killed and reopened mid-flow
- [ ] Offline / low-connectivity behavior

### 6f. Backend / API / Data Changes

- [ ] Data correctness validated (not just UI correctness)
- [ ] Idempotency tested
- [ ] Backward compatibility with existing data
- [ ] Migration tested (if data migration is involved)
- [ ] Error handling at the API level (bad inputs, server errors)
- [ ] Rate limiting / throttling behavior

### 6g. Brand Onboarding / Activation Features

- [ ] Brand in different states: new (no products), products but no orders, active
- [ ] Faire Direct vs. non-Faire Direct brand distinction
- [ ] Insider vs. non-Insider brand distinction
- [ ] Multi-product brand vs. single-product brand
- [ ] Partial completion / return state
- [ ] Invite flow perspective: inviting brand + invited brand (if relevant)

---

## Output Severity Guide

Use this to determine the overall spec status. Map severities to **action items** in
`references/review-output-template.md` — do not create separate severity
sections.

See `references/severity-rubric.md` for downgrade/omit rules and deduplication.

| Spec Status   | Criteria                                                                    |
| ------------- | --------------------------------------------------------------------------- |
| ✅ LGTM       | No 🟡 follow-ups; overall coverage is solid based on readable sources       |
| 🟡 Follow-ups | One or more 🟡 follow-ups, including setup, coverage, or source-access gaps |

---

## Review Comment Templates

Use these as starting-point comment text when leaving feedback:

### For missing user types

> "To make this spec executable, please specify which user types are needed to
> test (e.g., brand, retailer, admin). If any tests require a specific type of
> user (e.g., Insider brand, Faire Direct retailer), please note those requirements."

### For missing control arm

> "This spec covers the treatment arm but is missing test cases for the control
> (holdout) group. Please add control arm test cases — we need to verify both
> what the treated user sees AND that the control user sees the unchanged experience."

### For missing mobile viewport

> "The feature touches the UI on web but there are no mobile viewport test cases.
> Please add at least one test case verifying the layout on a 375px-wide mobile
> viewport (or confirm that mweb is explicitly out of scope)."

### For unchecked prompt rows

> "Prompt rows [X, Y, Z] are unchecked but don't have corresponding test cases in
> the test plan. Please either add test cases for them or mark them N/A with a
> brief reason."

### For missing analytics validation

> "No test cases currently validate that analytics/logging events fire correctly.
> Please add at least one test case that verifies [key event name] fires when
> [user action]. This is especially important since it's an XP feature — we need
> to confirm the exposure event fires."

### For missing negative/error cases

> "The test plan covers the happy path well but is missing negative/error test
> cases. Consider adding: (1) what happens if [required action fails], (2) what
> the user sees in the error state, and (3) what happens at the edge of [boundary
>
> > condition]."

### For AI co-authored spec with scope drift

> "A few test cases here seem to be generic AI-generated cases that don't directly
> correspond to what's in the eng spec. Specifically, [test case X] — can you
> confirm this behavior is actually in scope for this change?"
