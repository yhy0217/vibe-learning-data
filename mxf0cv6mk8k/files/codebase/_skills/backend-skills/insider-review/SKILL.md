---
name: insider-review
description: >
  Review checklist for Faire Insider PRs, with membership lifecycle as the primary focus. Always
  triggers when a PR touches membership state transitions, the `memberships` table, `DbMembership`,
  `InsiderMembershipManager`, the membership charge/resume crons in `backend-payments`, the
  `MembershipEvent` replication or audit contracts, or the read-only membership replicas in
  `retailers-persistence` and `carts`. Also covers Insider benefit/coverage code, Insider settings
  and offers, and monolith to `retailers-insider` migration parity. Reports the diff's
  logical behavior change and flags Insider coverage it removes or weakens. This skill reviews a diff; it
  does not author or edit code — for writing Insider code use the `insider-membership-lifecycle`
  and `insider` feature guides, and `kotlin-review` for style. Trigger phrases - "review this
  Insider PR", "does this break membership lifecycle", "is this state transition safe", "Insider
  membership review", "review the membership state machine changes".
disable-model-invocation: true
user-invocable: true
argument-hint: "[PR number | PR url | branch | blank for the working tree]"
allowed-tools:
  - Read
  - Grep
  - Glob
  - Bash
metadata:
  id: c12262fa-db4e-4368-8f8d-425d7b194707
  version: 9
  product_area: INSIDER
file_review_triggers:
  - "**/backend-insider/**/*.kt"
  - "**/com/faire/retailers/insider/**/*.kt"
  - "**/core-insider/**/*.kt"
  - "**/backend-payments/**/memberships/**/*.kt"
  - "**/*Insider*.kt"
  - "**/*Membership*.kt"
  - "protos/src/main/proto/faire/backend_insider/**/*.proto"
  - "protos/src/main/proto/faire/insider/**/*.proto"
content_review_triggers:
  - "InsiderMembershipManager"
  - "DbMembership"
  - "Membership\\.State\\.|ACTIVE_INSIDER_MEMBERSHIP_STATES"
  - "recordStateTransition|DbMembershipEvent"
  - "MembershipChargerTask|MembershipResumerTask|RealRetailerMembershipCharger"
  - "setMembershipToUnpaid|recoverMembershipFromUnpaid|resumePausedMembershipWithoutCharge|updateCancellationSchedule|setChargeInterval|handleActionAtPeriodEnd"
  - "actionAtPeriodEnd|pauseAtPeriodEnd|cancelAtPeriodEnd|pausedUntil"
  - "InsiderFinancialEventPublisher|InsiderLifecycleEventLogger"
  - "AdminInsiderTestingService"
  - "isOnRetentionOffer|acceptRetentionOffer|maybeGrantRetentionOffer"
---

# Insider Review Skill

## When This Skill Activates

Reviewing a diff that changes `backend-insider`, `retailers-insider`, `core-insider`,
`backend-payments/**/memberships/**`, `DbMembership` (source of truth in `backend-persistence`, or
its replicas in `retailers-persistence` / `carts`), the Insider protos, or any code reading
membership state to decide benefits. Auto-trigger on PR review, including "Ready for review".

## Scope and grounding (read first)

**Section 1 is the reason this skill exists** — lifecycle bugs charge real retailers, silently drop
benefits, or desync replicas, and rarely look wrong in the diff alone. Before flagging in
Sections 1–3, read `retailers/src/main/kotlin/com/faire/retailers/insider/.agents/skills/insider-membership-lifecycle/SKILL.md`;
it is normative for the state machine, the two `MembershipEvent` contracts, and these invariants.
For benefits/coverage, the companion spec is `.../skills/insider/SKILL.md`.

## Getting the diff

The argument names the change under review; with no argument, review the working tree
(`git diff main`).

- **PR number or URL** — `gh pr diff <n>` for the patch and `gh pr view <n> --json title,body,files`
  for context, or the GitHub MCP diff tool if one is wired up. Do not check the branch out.
- **Branch** — `git diff main...<branch>`.
- **Working tree** — `git diff main`.

Diff against `main`, not `green`: feature branches are cut from `green` but PRs target `main`, so
diffing against `green` hides commits and invents phantom ones.

Always read the **deleted** side of the patch, not just the file list. Section 7 is unenforceable
against an added-lines-only view, and a removed guard clause reads as "no change" in a file summary.

## Process

**Step 1 — Logical change summary.** Before any checklist finding, state what the diff does to
Insider behavior. One line per touched surface (transition, benefit gate, event contract, cron,
setting, replica), each in `before → after` form, and explicitly `no behavioral change (refactor)`
where that is the answer. Read enough surrounding code to tell a rename apart from a semantics
change; a diff that only moves code still needs the line, because Section 7 and Section 4 are both
judged against it. Keep it under ~10 lines — this is the reviewer's map, not a restatement of the
patch.

**Step 2 — Checklist.** Scan all changed files in one pass against every section. Report findings as
a numbered list: section, `[REQUIRED]`/`[RECOMMENDED]`, `file:line`, the offending snippet, and the
expected pattern. If nothing is found, say "No Insider checklist violations found." Still emit
Step 1.

Findings only — do not edit files, apply fixes, push commits, or post PR comments, reviews, or
Slack messages. This runs on other people's PRs; the output goes to the person who invoked the
skill, and publishing it is a separate, explicit instruction. `allowed-tools` withholds the edit
tools, but `Bash` can still write — the rule is the guardrail, not the tool list.

## Do Not Flag

- **`AdminInsiderTestingService`** (the monolith class in `backend-insider`) — deliberately
  bypasses the manager, audit trail, and terminal `CANCELED`. Safe only because
  `AdminInsiderCreateOrUpdateMembershipValidator` rejects when `env.isProduction`. Do flag
  anything making it production-reachable or weakening that guard.
- The unemitted `MEMBERSHIP_CANCELED_DUE_TO_MAX_PAYMENT_ATTEMPTS` event type — known, not dead code.
- Fixtures setting `state` and `active` together (e.g. `MembershipDbSeeder` for `UNPAID`, which has
  no helper). Flag only if they set one without the other.
- Visibility **narrowing**, new `public` symbols, or visibility on test sources. Widening is
  judged by folder in Section 4. A yawn-generated `Db*Table` inherits its entity's visibility, so an
  entity widened to reach its table is correct.
- Style nits (`kotlin-review` owns them) and PR-description prose — never gate a finding on the body.
- Speculation. No "Verify…", "Consider…", "Confirm…", or "ask the author whether…" comments. Assert
  a concrete effect or say nothing. **One comment per issue per PR.**

## Checklist

`[REQUIRED]` blocks approval; `[RECOMMENDED]` is a suggestion.

### 1. Lifecycle State Machine — the primary review target

**[REQUIRED]** Every production transition goes through `InsiderMembershipManager`
(`activateMembership` / `cancelMembership` / `renewMembership` / `setMembershipToUnpaid` /
`recoverMembershipFromUnpaid` / `resumePausedMembership` / `resumePausedMembershipWithoutCharge` /
`updateCancellationSchedule` / `setChargeInterval` / `handleActionAtPeriodEnd`). Flag callers that
mutate state themselves.

**[REQUIRED]** `active` is derived, never set independently:
`active == (state in ACTIVE_INSIDER_MEMBERSHIP_STATES)`.

```kotlin
dbMembership.state = Membership.State.PAUSED  // BAD — skips updateActiveField(); `active` goes stale
dbMembership.pauseMembership()                // GOOD — helper recomputes it
```

A transition to a state with no `DbMembership` helper needs one; flag the hand-written pair, or the
next caller copies it and drops half.

**[REQUIRED]** `CANCELED` is terminal — re-enrollment creates a new row. Flag transitions sourcing
from `CANCELED`, and loaders fetching "the retailer's membership" without excluding canceled rows
before mutating.

**[REQUIRED]** Every transition calls `recordStateTransition(...)`. Support and Admin read
`DbMembershipEvent`; a silent transition is unreconstructable.

**[REQUIRED]** Transitions map to a `Membership.EventType` in `membership_event.proto`. Flag a
transition with no event type, and an event type with no emitter (the unemitted one above is
grandfathered, not a precedent).

**[REQUIRED]** Side effects fire in the same write, not just the state change: audit
(`recordStateTransition`), replication (`MembershipEvent` via `getEvent()` on save), financial
(`InsiderFinancialEventPublisher.publishFor*`), analytics
(`InsiderLifecycleEventLogger.logInsider*Event`), retailer security log (`maybeCreateSecurityLog`,
for purchase/pause/resume), and lifecycle email. Flag a transition emitting a subset — especially a
missing financial event on a charge-affecting one.

**[RECOMMENDED]** Prefer token-based manager overloads (`setMembershipToUnpaid(membershipToken, …)`)
over those taking Payments' `WriteSession` and `DbMembership`; the latter couple the membership
write to Payments' transaction. Flag new call sites choosing the session-based overload.

### 2. Billing, Renewal & Dunning

**[REQUIRED]** The hourly `MembershipChargerTask` / `MembershipResumerTask` stay idempotent — a
partial run must be retryable without double-charging or double-transitioning. Flag cron work not
guarded by a state check or idempotence token.

**[REQUIRED]** A failed renewal moves to `UNPAID`; there is deliberately no auto-cancel after N
attempts. Flag any path adding automatic cancellation out of `UNPAID` — it ends memberships that
today recover on retry.

**[REQUIRED]** Period windows (`currentPeriodStartAt` / `currentPeriodEndAt` / `chargeInterval`)
roll forward exactly once per successful charge. Flag arithmetic yielding overlapping or zero-length
periods.

**[REQUIRED]** Pause must not charge for the paused window. Flag `actionAtPeriodEnd` left
inconsistent with `pauseAtPeriodEnd` / `cancelAtPeriodEnd` — `handleActionAtPeriodEnd` branches on
it, and a mismatch silently renews a membership the retailer paused or canceled.

**[RECOMMENDED]** Cost fields (`costCents`, `discountedCostCents`, `annualCostCents`, `discountBps`)
feed `calculateIncomingCostCents()`. Flag a cost change without the matching branch — stored cost
and charged amount then disagree.

**[RECOMMENDED]** Charge/refund changes: cross-check `financial-events-review`, which covers Insider
membership.

### 3. Event Contracts & Replication

**[REQUIRED]** The two `MembershipEvent` types are not interchangeable — flag conflation, or a
transition type added to the replication event:

- `com.faire.retailers.MembershipEvent` (`events-retailers`) — **replication**; field snapshot on
  every save, no transition type. This is what replicas consume.
- `com.faire.proto.insider.MembershipEvent` (`membership_event.proto`) — **audit**; built from
  `DbMembershipEvent`, carries `EventType`.

**[REQUIRED]** Every persisted change publishes the replication event, or the
`retailers-persistence` and `carts` replicas drift. Flag write paths bypassing the normal save.

**[REQUIRED]** Replicas are a strict read-only subset. Flag writes outside their
`MembershipEventConsumer`, and replica fields with no source-of-truth counterpart.

**[REQUIRED]** A source-of-truth field a replica consumer needs requires the consumer deployed
first. Flag same-PR producer+consumer changes; `backwards-compat-review` owns the contract details.

**[RECOMMENDED]** `membershipVersion` grandfathers existing members. Flag an unconditional benefit
field change (`localFreeShippingType`, `xbFreeShippingType`, `freeDutyType`, `discountBps`) with no
`membershipVersion` branch — it retroactively alters what members were sold.

### 4. Migration Parity (monolith → `retailers-insider`)

**[REQUIRED]** Some classes are genuinely duplicated mid-extraction (e.g.
`DbBrandCoverageShippingCostEstimationV2`, `InsiderFreeShippingRelationshipTypeExtensions`). Flag a
change to one whose counterpart needs it too — a one-sided fix is the most common Insider
regression, and it is invisible in a single-module diff. Confirm the counterpart actually shares the
behavior first: `AdminInsiderApi` and `AdminInsiderTestingService` exist on both sides as name
collisions with disjoint surfaces (monolith membership CRUD and the state bypass vs. extracted
free-shipping prediction and coverage helpers), so a change to one is not a parity gap.

Extraction mechanics beyond this parity check belong to the [service extraction playbooks](../service-extraction/SKILL.md); do not restate them.

**[RECOMMENDED]** Judge a widened visibility modifier by folder;
`retailers/src/main/kotlin/com/faire/retailers/insider/AGENTS.md` is
normative. `service/`, `jobs/`, and `persistence/*` publish a public surface by design — not a
finding. In `endpoint/`, `task/`, `backfill/`, `jobs/handlers/`, and `events/` the only public
declaration is that folder's Guice module, so flag a widening there and name what it leaks; an
action widened to reach it from a test wants a `*UserTester` extension in
`src/testFixtures/.../endpoint/`. Also flag a widened `@Inject internal constructor`, an enclosing
class widened rather than lifting the exposed nested type out, and a `Real*` impl widened rather
than adding an interface to the `retailers_insider_service_api` target.

**[RECOMMENDED]** A public service interface must be listed in `_SERVICE_API_SRCS`
(`.../insider/service/BUILD.bazel`); omitting it hides the interface from the consumer folders, and
the repair that still compiles is a `deps` edge on the full `retailers_insider_service` target.
Flag that edge — it restores the endpoint-test coupling the split removed.

### 5. Benefits, Coverage & Eligibility

**[REQUIRED]** Gate benefits on state, not row existence — `PAUSED` / `CANCELED` / `UNPAID`
memberships still have a row.

```kotlin
val isInsider = membership != null                                    // BAD
val isInsider = membership?.state in ACTIVE_INSIDER_MEMBERSHIP_STATES // GOOD
```

**[REQUIRED]** Benefits are read on hot paths (checkout, search filters, layout banners). Flag added
uncached DB or RPC reads there.

**[RECOMMENDED]** Coverage computation belongs to the `retailers-insider` benefit pipeline, not the
lifecycle manager. Flag coverage logic leaking into a transition; read the `insider` spec before
commenting on eligibility.

**[RECOMMENDED]** Retention offers are once per retailer (`maybeGrantRetentionOffer` returns early
if an `INSIDER_RETENTION_OFFER` exists). Flag paths granting a second, or setting
`isOnRetentionOffer` without adjusting pricing.

### 6. Adjacent Concerns

**[REQUIRED]** Insider settings (`core-insider-settings`) gate eligibility and incentives, not the
state machine. Flag a setting check inside a transition — a flip must not strand a membership
mid-state, nor a rollback orphan memberships created under treatment.

**[REQUIRED]** Split lifecycle changes from benefit changes; that is two blast radii in one review.

**[REQUIRED]** Cron changes shipping with no idempotence regression test — run twice, assert one
charge and one transition. This is the only standalone finding for a _missing new_ test: otherwise
an absent test is not a finding, and branches already covered need no extra assertions. Coverage the
diff **removes or weakens** is Section 7, which has no such restraint.

**[RECOMMENDED]** When already flagging a Section 1 defect, note if nothing asserts the
post-transition `state`/`active` or the `DbMembershipEvent` row. Prefer `MembershipLifeCycleTest`
and `MembershipDbSeeder` over hand-built rows — that is how `state`/`active` inconsistencies enter
fixtures; replica changes want a `MembershipEventConsumer` test.

**[RECOMMENDED]** Sequence cross-module work: proto/event-type → consumer/replica →
producer/transition → settings rollout (Graphite). Rollout staging, `defaultTestValue` divergence,
and cleanup ordering belong to `settings-review-backend`.

### 7. Test Coverage Retention

Scope: tests the diff **deletes or modifies**. A test the diff never touches is out of scope, and a
gap it merely fails to fill belongs to Section 6. Judge every finding here against the Step 1
summary — retiring coverage for behavior that intentionally changed is correct; retiring it under a
refactor is a defect. Name the Insider path left uncovered, never just "coverage dropped".

**[REQUIRED]** A deleted, renamed-away, `@Disabled`/`@Ignore`d, or commented-out test that exercised
a membership transition, a `MembershipEventConsumer` / replica path, a charge or dunning path, or a
benefit gate. Say which of those is now unexercised.

**[REQUIRED]** An assertion removed or loosened inside a retained test — most often the
post-transition `state`/`active` pair, the `DbMembershipEvent` row, a financial-event emission, or a
charged amount. Swapping an exact assertion for an existential one (`isNotNull`, `isNotEmpty`,
`hasSizeGreaterThan`) on any of those is a loosening.

**[REQUIRED]** A narrowed input set: states dropped from a parameterized case list or a
`Membership.State` enum loop, an `EventType` case removed, or a boundary case (`UNPAID` recovery,
`CANCELED` re-enrollment, pause-then-renew) deleted from an otherwise intact test.

**[REQUIRED]** An expectation edited to match new production behavior while Step 1 says the
production change was a no-op refactor. Either the refactor is not behavior-preserving or the test
was wrong before; both need an answer in the PR.

**[RECOMMENDED]** An integration test converted to component or unit — flag only when the
replacement no longer covers the transition end-to-end (persistence write plus event emission).
A conversion that keeps that path is the intended outcome; do not flag it.

**[RECOMMENDED]** Coverage moved rather than deleted during monolith → `retailers-insider`
extraction: pair with the Section 4 parity check and confirm the destination test asserts what the
deleted one did, rather than assuming the move was faithful.
