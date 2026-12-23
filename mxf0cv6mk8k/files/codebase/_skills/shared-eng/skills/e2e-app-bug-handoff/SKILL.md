---
name: e2e-app-bug-handoff
description: >
  File one clear Bug ticket for the owning team when a failing or jailed E2E
  test is a high-confidence application bug, and link it to the source ticket.
  Use after an E2E failure is classified as an application bug, instead of only
  commenting on the jail or triage ticket. Called by repo fix skills such as
  e2e-fix.
metadata:
  product_area: E2E
  id: b0153b8b-82f5-4c77-9c7d-d88fb5beb45a
  version: 1
---

# E2E App-Bug Handoff

The owning team has not seen the E2E run. One ticket should give them what they need to confirm and
fix the bug. This skill files that ticket. It never edits the test, changes jail state, closes the
source ticket, or posts to Slack.

The caller supplies the classification and its confidence, the exact test identity, and the
**source ticket** (for example a flaky-jail ticket), if there is one.

## Decide

- **`high` confidence:** run the steps below.
- **`medium` or `low` confidence:** comment the evidence, what is unverified, and the likely owner on
  the source ticket. File nothing. With no source ticket, return that evidence and owner in the result
  as `skipped` with the reason.

Treat confidence as `high` only when all of these hold:

- The same failing step or request in at least two distinct failing runs.
- App-side evidence: an application-level rejection or UI state that contradicts a valid flow. A
  locator timeout, a gateway or availability error, or a request timeout is not.
- A mechanism traced to code, with `file:line`.
- When it fails only sometimes, a repeatable pattern that explains why.
- No test-side cause: the steps, data, and waits are the same on every run, and the test's inputs are
  not computed from changing state such as the clock or random values.

## Steps

1. **Owner.** Call `e2e:get_e2e_test_ownership` with the exact test-tracker `testSuite`, bare
   `testMethod`, and `project` (and `testGroup` and `repo` when known). Never guess an owner it does
   not return.
2. **Reuse.** Call `linear:list_issues` for an open issue that matches the test, endpoint, or error
   text. If one matches, comment the new evidence on it and use it as the bug ticket. Go to step 4.
3. **File.** Call `linear:save_issue` with the content from `references/app-bug-ticket.md`.
   - Team: the source ticket's team. With no source ticket, map `owningPod` with `linear:list_teams`.
     If no team matches, file nothing and put the full write-up in one comment on the source ticket,
     saying why.
   - Labels: the source ticket's Product Area label and `Bug`. Use only labels you looked up.
   - Priority: the team default. No assignee.
4. **Link both ways.** Name the source ticket in the bug ticket. Comment the bug ticket's link on the
   source ticket.
5. **Report.** Return the bug ticket URL and whether it was `created`, `reused`, or `skipped` with the
   reason. A Linear error does not fail the run: say so and put the write-up in one comment on the
   source ticket.
