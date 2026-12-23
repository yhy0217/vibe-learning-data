---
name: financial-events-review
description: >
  Review PRs involving financial events. Use when a PR modifies FinancialEvent,
  FinancialEventItem, FinancialEventMetadata, FinancialEventItemMetadata,
  EventType, EventItemType, any *Publisher or *Builder in a financial_events
  package, FinancialEventConsumer, dedup logic, proto files in protos-payments
  or protos-backend-payments (e.g., internal_financial_events_api.proto), DB
  migrations on financial_events or financial_event_items tables, or financial
  flows such as payments, refunds, returns, credits, order invoice/payout
  calculations, shipping costs, commissions, ads charges, insider membership,
  issue reports, exclusivity settlements, or payment plans. Detects structural
  changes, missing emissions, missing backfills for cost/invoice calculation
  changes, removed event/item types, metadata breaking changes, idempotence
  token changes, consumer dedup changes, legal entity calculation changes, and
  DB schema migration impact.
paths:
  - backend/backend-financial-events/**
  - core/core-financial-events-api/**
  - core/core-financial-event-facts/**
  - payments/src/**/financial_events/**
  - shipping/src/**/financial_events/**
  - shop-integration/src/**/financial_events/**
  - ads-server/*/src/**/financial_events/**
  - backend/*/src/**/financial_events/**
  - core/*/src/**/financial_events/**
  - events/*/src/**/financial_events/**
  - backend/*/*/src/**/financial_events/**
  - payments/src/**/FinancialEvent*.kt
  - shop-integration/src/**/FinancialEvent*.kt
  - backend/*/src/**/FinancialEvent*.kt
  - core/*/src/**/FinancialEvent*.kt
  - events/*/src/**/FinancialEvent*.kt
  - protos/src/main/proto/indigofair/internal_financial_events_api.proto
  - protos/**/payments/**/*.proto
  - core/*/*/src/**/FinancialEvent*.kt
metadata:
  id: 59c4a0e8-c1d9-4e1d-ae98-de0c8a904e47
  version: 3
  product_area: FINANCIAL_EVENTS
review_model: sonnet
file_review_triggers:
  - "**/FinancialEvent*.kt"
  - "**/FinancialEventItem*.kt"
  - "**/FinancialEventMetadata*.kt"
  - "**/FinancialEventItemMetadata*.kt"
  - "**/FinancialEventConsumer*.kt"
  - "**/FinancialEventQueries*.kt"
  - "**/financial_events/**/*.kt"
  - "**/financial-events/**/*.kt"
  - "**/backend-financial-events/**/*.kt"
  - "**/protos-payments/**/*.proto"
  - "**/protos-backend-payments/**/*.proto"
content_review_triggers:
  - "\\bFinancialEvent(Item|Metadata|ItemMetadata|Consumer|Queries)?\\b"
  - "\\b(EventType|EventItemType)\\."
  - "getTokenForCalculatingLegalEntity"
  - "\\b(financial_events|financial_event_items)\\b"
  - "internal_financial_events_api"
  - "idempotenceToken|idempotence_token"
---

# Financial Events Review Skill

## Review objective

Catch structural, emission, and correctness issues in financial event changes
before merge.

## Scope and grounding (read first)

This skill reviews the **financial-events framework**: `EventType`/`EventItemType`,
`FinancialEvent(Item)Metadata`, publishers/builders, the consumer + dedup/idempotence
path, legal-entity attribution, and `financial_events*` schema/proto. A `FinancialEvent`
symbol appearing in the diff does **not** put the surrounding business logic in scope.

**Write no comments.** The only exception is a concrete, diff-visible financial-events
defect from Steps 2–4 with a one-line failure case ("on input X, Y happens instead of Z"),
or Step 5 exception 2 (missing test coverage for dedup/idempotence changes).
Specific prohibitions:

- Never post speculative "might", "consider", or "should also" comments.
- Never comment on general business logic near a publisher that does not gate whether
  a `FinancialEvent` is emitted.
- Never comment on upstream CRM / discount replication math that does not feed into
  emitted `FinancialEvent` payloads.
- Never flag metadata modeling preferences that do not break backward-compatible
  deserialization (Step 2).
- Never flag documentation nits.

If a null check, branch, or retry decision directly gates emission, treat it as a
potential missing-emission concern (Step 3). If the diff changes amounts or metadata
copied into emitted event items, that portion is in scope.

**Don't re-flag a decision the PR already made.** If the PR body explicitly documents
an idempotence-token / legal-entity / dedup change **and** records team sign-off (e.g.
payments-team approval or a linked discussion), do not block or restate it. At most
leave a single brief non-blocking note; if it's fully addressed, say nothing.

## Review procedure

### Step 1: Identify financial event surface area

- List all `EventType` and `EventItemType` values added, removed, or renamed.
- List all `FinancialEventMetadata` or `FinancialEventItemMetadata` subclasses
  added or modified.
- List all publisher classes (`*Publisher`, `*Builder`) added or changed.
- Identify business flow methods modified by the PR that have financial
  impact — for example, shipping cost logic or free shipping logic (affects
  all unpaid orders), commission calculation changes, order invoice or payout
  calculation changes, refund or credit issuance logic, or payment plan
  adjustments.

### Step 2: Check structural changes

- Verify new `EventType` and `EventItemType` values follow the existing
  naming patterns already established in their respective enums.
- Verify new `EventType` values are added to `getTokenForCalculatingLegalEntity()`
  in `FinancialEvent.kt` with the correct token (`brandToken`, `retailerToken`,
  or `brandOrderToken`).
- Verify that any new `EventType` requiring type-specific metadata has a
  corresponding sealed subclass added to `FinancialEventMetadata`.
- **Event type or item type removed**: Flag removal of any `EventType` or
  `EventItemType` value as **blocking**. These enums are stored with
  `@Enumerated(EnumType.STRING)`, so historical DB rows must still
  deserialize through the enum long after producers stop emitting the value.
  A `@Deprecated` annotation alone does not make removal safe. Require either
  (a) a tolerant-reader approach (e.g., mapping unknown string values to a
  sentinel) or (b) a data migration that rewrites all persisted rows before
  the enum value is removed.
- **Legal entity calculation changed**: Verify that any change to
  `getTokenForCalculatingLegalEntity()` is intentional. A wrong token
  assignment causes events to be attributed to the wrong legal entity,
  producing incorrect financial records. Flag for explicit confirmation from
  the payments team.
- **Metadata changes**: Ensure any changes to `FinancialEventMetadata` or
  `FinancialEventItemMetadata` sealed subclasses and their fields are
  backward compatible. The payments consumer deserializes these; breaking
  changes cause deserialization failures or silent data loss.
- **Idempotence token logic changed**: Flag a change to idempotence token
  construction logic for an existing event type as **blocking** — it risks
  colliding with tokens already in the database (valid events silently skipped)
  or breaking the `idempotenceToken.startsWith(eventType.name)` invariant. Only
  new event types should define new idempotence token formats. **But** if the
  PR body already documents this change and records team sign-off (payments-team
  approval or a linked discussion confirming old events won't be re-driven), the
  decision is made — do not block or restate it (see "Don't re-flag" above).

### Step 3: Check for missing emissions and calculation changes

- For each modified financial flow that has financial impact, verify a
  corresponding `FinancialEvent` is emitted via a publisher. Flag a
  **missing emission** when you can show concretely that new or modified code
  causes a financial movement without emitting a `FinancialEvent`, **and** no
  downstream/queued step emits it instead. If a job or follow-up event may
  carry the emission, it is not a confirmed gap — do not flag it.
- Check that newly added payment, refund, credit, return, or settlement code
  paths call a publisher to emit the appropriate event.
- Verify that no existing event emission is accidentally removed, bypassed by
  a new code path, or silently skipped by a changed conditional branch
  (including modified `if` checks, feature flag guards, or null checks).
- **Cost or invoice calculation changed** (high priority — this is where most
  real issues have occurred): When the PR modifies order invoice calculations,
  order payout calculations, shipping cost or free shipping logic, commission
  calculations, or any other logic that feeds into the `amount` or
  `eventItems` amounts of a `FinancialEvent`, verify that a backfill is
  planned or written to update already-emitted events whose payout or charge
  would be affected by the change. Without a backfill, historical events
  remain inconsistent with the corrected calculation, producing incorrect
  financial reconciliation. Flag the absence of a backfill as **blocking**.

### Step 4: Check consumer and DB impact

- **Consumer dedup or idempotence logic changed**: Flag any change to
  `FinancialEventConsumer`, deduplication logic, or idempotence token lookup
  in `FinancialEventQueries` as **blocking**. Changes to idempotence or dedup
  logic for existing events are inherently dangerous — duplicate processing
  produces double-counted financial records, and overly aggressive dedup
  silently drops events. Require explicit justification before approving.
- **DB schema migration impact**: When a migration file (`*.sqm`) modifies
  the `financial_events` or `financial_event_items` tables, ensure schema
  changes are backward compatible. Follow the general backward-compatibility
  guidance in the `backwards-compat-review` skill — the same rules apply
  here. Additionally, verify the migration does not remove data
  needed for financial reconciliation or audit purposes.

### Step 5: Test coverage (do not nag)

Runtime invariants (idempotence-token prefix, amount consistency, timestamp
ordering, metadata-type match, legal-entity token correctness) are already enforced
by the `FinancialEvent` `init` block and existing publisher integration tests, so
missing tests rarely let a real bug through.

**Do not post test-coverage-only findings.** Absence of a test is not, by itself,
a finding — do not suggest new tests, round-trip tests, or fuller assertion structure
unless one of the exceptions below applies.

The **only** exceptions:

1. A specific **changed** branch carries a concrete, diff-visible correctness defect
   (per Steps 2–4) that no test exercises **and** you are flagging the defect itself —
   then you may add, as a secondary sentence, that it is also untested.
2. A change to `FinancialEventConsumer`, deduplication logic, or idempotence token
   lookup (Step 4) includes no regression test covering the new dedup or idempotence
   behavior — you may flag the missing test coverage as **blocking** alongside the
   Step 4 finding, because duplicate/drop behavior is high-risk and hard to catch
   without explicit regression tests.

Never raise test coverage as a standalone finding outside of these two cases.

## Reviewer output guidance

- **Reserve "blocking" for a demonstrated correctness or financial-integrity
  defect** — a wrong/duplicated/dropped event, a wrong amount, a missing backfill,
  an unsafe enum/idempotence/dedup change, or a backward-incompatible
  metadata/schema change. Do **not** prefix `BLOCKING:` onto suggestions, test
  coverage (except as specified in Step 5 exception 2), design preferences, or
  documentation.
- **One comment per issue.** Never repeat the same finding across lines or files.
- For missing event emissions, include the suggested `EventType` value and
  the publisher class that should emit it.
- For amount calculation or backfill issues, describe the financial impact
  and why it produces incorrect records.
- Include exact file paths and line numbers in feedback so remediation is
  actionable.
