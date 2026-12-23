---
name: service-extraction
description: >-
  Plan, implement, or review backend monolith-to-service extraction: enforce
  cross-cutting extraction PR guardrails (source-of-truth gating, ownership,
  replication timing); scope a flow or trace endpoint, job, and entity
  dependencies; move business logic and writable source-of-truth entities into
  *-migrating modules; give a service read-only replicated views; split
  transactions before gRPC; add shadow/dark reads; bind shared :core calculator
  DataLoaders; decouple monolith test fakes and testFixtures from -migrating
  classes via fake RPC and ServiceEventFixture replication; convert MySQL
  schemas to CockroachDB .sqm migrations; remove dual-DB routing and ServiceMigrationConfiguration after @CrdbDefaultCustom cutover; triage
  shadow-mode cross-service write violations; refresh SERVICE_EXTRACTION.md; or
  research extraction guidance. Not for ordinary MySQL migrations, unrelated
  DataLoaders, ordinary monolith Kotlin changes, or SERVICE_BOUNDARY.md.
argument-hint: "<route> [args]"
metadata:
  id: 8712d9c8-61c7-4e27-ba8f-a4760091b714
  version: 1
  product_area: SERVICE_EXTRACTION
  subject-reviewer:
    subject: Service extraction
    file_review_triggers:
      - "*/src/main/resources/db/migration/com/faire/**/*.sqm"
      - "**/*DataLoader*.kt"
      - "**/*Calculator.kt"
      - "**/ShipToAddress*.kt"
      - "**/ShippingAddressResolver*.kt"
    content_review_triggers:
      - '\binterface\s+DataLoader\b'
      - '\w+\.DataLoader\b'
      - "bind<[^>]*DataLoader>"
      - "bestAddress|bestLocation|bestGeoLocation"
      - 'TODO\(|NotImplementedError|serverError\(\)'
---

# Service extraction

Choose the row that matches the requested work and read its reference before acting. When
invoked with an explicit route (for example `/service-extraction update-status retailers/`),
jump directly to that row's reference. Read only the matching references. For planning,
changing, or reviewing extraction code, also read the [guardrails](references/guardrails.md).
If a change spans multiple steps, apply each relevant reference; a schema migration, an
ownership move, and a replicated view are different steps. If conversation context is
compacted mid-task, re-read `references/guardrails.md` and the active playbook before
continuing edits.

| Command                             | Intent                                                                                             | Reference                                                                      |
| ----------------------------------- | -------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------ |
| `guardrails`                        | Enforce cross-cutting extraction PR rules (source-of-truth gating, ownership, replication timing)  | [Guardrails](references/guardrails.md)                                         |
| `plan-refactor`                     | Scope the extraction or decide what moves and in what order                                        | [Plan the refactor](references/plan-refactor.md)                               |
| `analyze-migration-dependency`      | Map dependencies of a specific endpoint, task, job or service class for a target service           | [Analyze migration dependencies](references/analyze-migration-dependency.md)   |
| `migrating-entity`                  | Physically move a writable entity and its source of truth during the shared-DB phase               | [Migrate an entity](references/migrating-entity.md)                            |
| `replicated-view`                   | Give a service a read-only projection of a monolith-owned entity                                   | [Create a replicated view](references/replicated-view.md)                      |
| `transaction-split`                 | Separate migrating writes from other writes before introducing RPC                                 | [Split a transaction](references/transaction-split.md)                         |
| `dark-reads`                        | Compare local and remote read results without changing the user-facing result                      | [Add dark reads](references/dark-reads.md)                                     |
| `shared-dataloaders`                | Implement or bind per-service implementations of a shared `:core` calculator's nested `DataLoader` | [Share a calculator DataLoader](references/shared-dataloaders.md)              |
| `test-fixture-replication`          | Remove a monolith test fake's dependency on `-migrating` production code through replication       | [Replicate test fixtures](references/test-fixture-replication.md)              |
| `crdb-schema-conversion`            | Translate a MySQL table to a phase-2 CockroachDB schema                                            | [Convert a CRDB schema](references/crdb-schema-conversion.md)                  |
| `remove-dual-db-routing`            | Remove routing, enforcement and key resolvers after migration to `@CrdbDefaultCustom`              | [Remove dual-DB routing](references/remove-dual-db-routing.md)                 |
| `triage-source-of-truth-violations` | Categorize shadow-mode source-of-truth write violations for a Linear project                       | [Triage ownership violations](references/triage-source-of-truth-violations.md) |
| `update-status`                     | Refresh, check drift in or onboard `SERVICE_EXTRACTION.md` without rewriting narrative             | [Update extraction status](references/update-status.md)                        |
| `skill-research`                    | Research or draft extraction guidance from production examples                                     | [Research extraction guidance](references/skill-research.md)                   |

Dark reads are for reads only, not mutations, writes or calls to external vendor APIs.
For routine MySQL changes use `database-migrations`; for `SERVICE_BOUNDARY.md` use
`service-boundary-update`.

## Code review

When reviewing a pull request (automated via Faire Review or manually):

1. **Check whether the PR actually touches service extraction.** Some deterministic triggers
   (`TODO(`, `NotImplementedError`, `serverError()`, `*Calculator.kt`, `*DataLoader*.kt`)
   can match non-extraction diffs. If the diff is unrelated to service extraction or shared
   `:core` calculator `DataLoader`s, emit zero findings and stop.
2. **Always read [guardrails](references/guardrails.md)** for any applicable extraction PR.
3. **Load every matching reference in the table above** based on what triggered or appears
   in the diff:
   - `*.sqm` migration triggers → [Convert a CRDB schema](references/crdb-schema-conversion.md)
   - `DataLoader`, `Calculator`, `ShipToAddress`, `ShippingAddressResolver`, `bestAddress`,
     or placeholder triggers on a shared calculator seam →
     [Share a calculator DataLoader](references/shared-dataloaders.md)
   - Any other extraction pattern in the diff (`*-migrating` entity move, replicated view,
     transaction split, dark reads, monolith test fixture replication, dual-DB routing
     removal, `SERVICE_EXTRACTION.md` update) → load every corresponding reference and apply
     all of them together in this review pass.
