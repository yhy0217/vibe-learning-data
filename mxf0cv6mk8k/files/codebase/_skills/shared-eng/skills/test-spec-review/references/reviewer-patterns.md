# Reviewer Patterns Reference

This file encodes the recurring feedback themes, missing test case patterns, and
review instincts observed from senior test engineers' review work in #test-spec-reviews
over the past 6+ months.

Use this as an intelligence layer when evaluating any test spec **during Step 5
(internal analysis)**. Published output is action-items-only — see
`references/review-output-template.md` and `references/severity-rubric.md`.

When a pattern below suggests flagging something, still apply the **evidence-only rule**
and **actionability gate**: confirm the gap exists in the spec, then include at most one
concise bullet in the final output.

---

## The 12 Mandatory Prompt Table Categories

Every test spec using the Faire prompt template must have test cases addressing
these 12 areas. Flag any that have no corresponding test case rows in the test plan:

1. **Feature works as expected** — happy path, core functionality
2. **Users who should NOT see the feature** — exclusion criteria, flag-off behavior
3. **Edge cases and boundary conditions** — limits, empty states, concurrent access
4. **Error and failure states** — what happens when things go wrong
5. **Interaction with other features** — adjacent features, experiments that overlap
6. **Platform coverage** — web desktop, web mobile/mweb, iOS, Android, admin
7. **Viewport/responsive behavior** — if UI changes: tablet, mobile, desktop
8. **User type coverage** — brands, retailers, new users, existing users, admins
9. **Experiment/control cases** — if XP: control arm and each treatment arm
10. **Logging and analytics** — event tracking, metrics, A/B experiment metrics
11. **Rollout and flag behavior** — gradual rollout gates, feature flag on/off
12. **Non-functional** — performance (page load, LCP), accessibility (a11y),
    SEO (if relevant), localization (if relevant)

---

## Setup Section Issues Flagged Frequently

- **Missing setting names**: flag vague setup like "enable the feature flag" without
  the actual setting name — see Setup omit rules in `severity-rubric.md`.
- **No link to setup documentation**: for complex multi-step setups, expect either
  inline steps or a link to a setup doc.
- **Missing credentials/tokens**: often catches missing brand token, retailer
  login credentials, or missing admin access notes.
- **No mention of setup dependencies**: flags when Setting A must be enabled before
  Setting B, or when a setting takes time to propagate.
- **Mobile specs missing TestFlight/APK links**: always checks for build links on
  any iOS/Android spec.
- **Missing task runner steps**: for features requiring background jobs (email sends,
  order state changes), flags if no task-runner command is mentioned.
- **Admin panel vs. browser extension**: clarify whether a setting is set via the
  admin panel or via the browser extension (distinguishes between Faire's internal
  admin and the Brand/Retailer extension).
- **Brand onboarding sandbox accounts**: flag when a test spec doesn't call out that
  a fresh brand account (vs. an existing one) is needed.
- **Unclear experiment flag name**: always want the exact experiment flag/key name
  so testers know exactly what to set.
- **Missing notes on experiment split**: for XPs, note the traffic allocation
  percentages or which retailers/brands are in the test group.
- **Test account setup for Faire Direct**: frequently ask for specific FD brand
  tokens or retailer accounts that are known to work with FD features.

---

## Test Plan Issues Flagged Frequently

- **Overly generic test case titles**: "Test the feature" or "Verify behavior" —
  want actionable, step-by-step cases.
- **No negative/failure test cases**: add suggestions like "What happens if the user
  dismisses the modal?" or "What if the API call fails?"
- **Control arm not tested for experiments**: always call out when an XP spec only
  tests the treatment but doesn't include a control (holdout) test case.
- **No mweb/mobile viewport test**: for any UI change, if only desktop cases are
  present, flag the missing responsive test.
- **Adjacent feature interactions missing**: check for test cases like "does feature
  X still work when feature Y is also enabled?"
- **Logging/analytics not validated**: flag missing test cases like "verify that
  [event_name] fires when user performs [action]".
- **Missing edge cases for financial/terms features**: for any feature involving
  Faire Pay, terms increases, credit, or payment instruments — always ask "what
  happens at the boundary?" (e.g., exactly at the credit limit, exactly at the
  threshold).
- **Incomplete user journey coverage**: flag specs that test individual UI states
  but don't test the full user journey from start to finish.
- **New vs. returning user behavior not distinguished**: flag when a spec doesn't
  differentiate test cases for first-time users vs. returning users, especially for
  onboarding flows.
- **Missing rollback/undo behavior**: for actions that can be undone (e.g.,
  cancellations, reversals), ask "can the user undo this, and is that tested?"
- **Multi-step flows need test cases for each step**: for flows with multiple
  screens/steps, expect at least one test case per step, including forward and
  backward navigation.
- **Cursors and pagination**: for any feature that involves lists, ask "is there a
  test case for the paginated/cursor-based state?"

---

## Scope Section Issues

- **Scope doesn't match the eng spec**: verify that out-of-scope items in the test
  spec aren't actually in scope per the eng spec (and vice versa).
- **Missing platform callout**: if the eng spec mentions mobile changes but the
  test spec only mentions web, flag it.
- **Feature summary too vague**: "Please describe what specific behavior is changing,
  not just the feature name."

---

## Process/Meta Issues

- **Prompt rows not checked off**: check that every row in the prompt checklist is
  either checked or explicitly marked out-of-scope.
- **AI Co-authored specs with hallucinated cases**: when specs are marked "AI
  Co-authored", verify that test cases actually match the real feature scope and
  aren't generic hallucinated tests from the AI.
- **Specs submitted too close to testing party date**: flag when there isn't enough
  time for a proper review.

---

## Experiment Methodology Issues

- **Both control and treatment must be verified**: never accept an XP test spec that
  only tests the treatment arm.
- **Exposure logging not tested**: for any experiment, flag if there's no test case
  verifying that the exposure event fires (i.e., user is correctly bucketed and
  logged as exposed).
- **Missing "experiment disabled" test case**: for kill-switch-style features, ask
  "what does the user see when the experiment is 100% off?"
- **Secondary metric validation**: for XPs with business metrics (conversion,
  retention), ask if there are test cases that validate the metric-driving behavior
  is actually triggered.

---

## Platform / Integration Issues

- **API and backend correctness not tested**: for backend changes, flag if there are
  no test cases that verify data correctness (not just UI correctness).
- **Email/notification test cases**: for any feature that triggers emails, ask "is
  there a test case to verify the email is sent and the content is correct?"
- **Third-party integration edge cases**: for Shopify, POS, or external integrations,
  always look for "what happens if the third-party system is unavailable?"

---

## Brand-Specific Issues

- **Brand state coverage**: check that test cases cover different brand states:
  - New brand (just signed up, no products yet)
  - Brand with products but no orders
  - Brand with active orders
  - Brand with specific subscription tier (Insider, non-Insider)
  - Brand with specific settings enabled/disabled
- **Faire Direct brand tests**: for any FD-touching feature, ask whether the test
  covers brands using FD vs. non-FD brands.
- **Brand token specificity**: often ask "which specific brand token should be used?"
  and call out when the setup is too vague. **Exception:** see Setup omit rules in
  `severity-rubric.md`.
- **Multi-product, multi-variant brand**: for brand page or product listing features,
  flag when tests only use a single-product brand and miss multi-product edge cases.

---

## Onboarding and Activation Flows

- **Onboarding step dependencies**: for onboarding flows, track which step comes
  before which and flag test cases that skip prerequisite steps.
- **Partial completion states**: ask "what if the brand starts the flow but doesn't
  finish? Do they see the correct state when they return?"
- **Invite and signup flows**: for invite-based flows, always ask about the invited
  brand vs. the inviting brand — are both perspectives tested?

---

## Analytics and Logging

- **No Datadog event validation test case**: for any feature that should fire
  analytics events, ask for test cases that verify the events fire (using browser
  developer tools or DataDog/PostHog verification).
- **Missing experiment exposure event test**: for XPs, want a test case confirming
  the exposure/impression event is fired when a user is exposed.
- **Missing funnel step validation**: for multi-step flows, ask "is there a test
  case that checks that each step of the funnel fires its analytics event?"
- **Logging for error states**: flag when error state handling isn't instrumented.
- **Dashboard/metric validation**: for features tied to business metrics, ask if
  there's a way to verify the metric changes as expected.

---

## Automation and Agentic Testing

- **Can this test case be automated?** — for regression-critical test cases, flag
  which ones are good candidates for Playwright automation.
- **Testability**: flag test cases that are hard to test manually due to timing
  dependencies and ask if there's a way to seed the data or mock the timing.
- **Task runner commands**: be very specific about which tasks need to be run before
  testing and the exact CLI commands or admin paths.

---

## Cross-Cutting Patterns (All Reviewers)

These gaps are flagged by all three reviewers consistently:

### The "Big 5" Always-Missing Test Cases

1. **Control arm test case** — for any XP: "What does the control user see?"
2. **Feature flag OFF test case** — for any flag-gated feature: "What is the
   baseline experience with the flag off?"
3. **Mobile/mweb viewport** — for any UI change: at least one mobile test case.
4. **Error/failure state** — for any user action: what happens when it fails?
5. **Analytics/logging validation** — for any important user action: does the
   event fire?

### Completeness Signals All Three Check

- Every prompt row is checked off or marked N/A.
- Test cases have numbered, sequential steps (not vague paragraphs).
- Setup section is self-contained — a new tester could follow it without prior
  context.
- Out-of-scope section explicitly lists things that could be confused as in-scope.
- Launch date is set and the spec is complete at least 3 business days before the
  testing party.

### Feature-Type-Specific Patterns

**For experiments (XP):**

- Control arm + all treatment arms
- Exposure event fires
- Experiment metrics are testable
- Flag name/key is specified
- Rollout percentage is noted if partial

**For UI-only changes:**

- All listed platforms (at minimum, web + mweb for web features; iOS + Android
  for mobile)
- Empty state rendering
- Loading state rendering
- Responsive breakpoints if layout changes

**For backend/API changes:**

- Data correctness validation (not just UI)
- Idempotency test (does retrying cause duplicate records?)
- Backward compatibility with existing data

**For email/notification features:**

- Email sends (with correct content)
- Email does NOT send when user is excluded
- Email link works correctly

**For financial/payment features:**

- Happy path payment flow
- Payment failure handling
- Boundary conditions (exactly at limits)
- Idempotency
- Refund/reversal cases

**For mobile-specific features:**

- TestFlight / APK build specified
- iOS and Android (or explicit callout that one platform is out of scope)
- Background state behavior (app backgrounded mid-flow)
- Deep link behavior (if applicable)

---

## Observed Patterns from AI Co-Authored Specs

When `AI Co-authored: Yes`, apply additional scrutiny:

- AI tends to generate generic test cases that sound plausible but don't match the
  actual feature behavior → verify every test case against the eng spec.
- AI often misses Faire-specific test setup requirements → check setup section
  carefully.
- AI sometimes duplicates test cases across sections → consolidate duplicates.
- AI tends to generate well-structured positive test cases but misses negatives →
  always add negative case suggestions.
- AI-generated analytics test cases are often vague ("verify analytics event fires")
  → suggest specific event names from the eng spec.

---

## Template Version Notes

**New template (March 2025+):** Uses prompt table with checkboxes, structured setup
section with subsections for credentials/settings/tasks, and a more explicit
in-scope/out-of-scope callout. Introduced as part of the "Rethinking Test Specs" initiative.

**Old template:** Less structured setup, no prompt checklist, free-form test plan.
If a spec uses the old template, note it but still apply the same review criteria.
