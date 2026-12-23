---
name: service-extraction-analysis
description: >
  Plan service extractions from the Faire monolith. Classify whether backend
  functionality that writes to a Hibernate entity should migrate to a dedicated
  service, stay in the monolith, or be refactored off the entity entirely. Use
  when evaluating service extraction scope for a JPA entity, triaging write
  sites for migration, deciding which code paths belong in a new service vs.
  the monolith, proposing capability boundaries, or planning extraction
  milestones.
metadata:
  product_area: AI_TOOLS
  id: 49eef537-7722-4d25-b0c3-a96e59b47481
  version: 1
---

# Service Extraction Analysis

Plan and classify code paths for service extraction from the Faire monolith.

This skill combines two complementary lenses:

1. **Capability-first framing** — start from the business capability being
   extracted, not the entity or table being moved.
2. **Write-site classification** — for each write path touching the entity,
   decide migrate / do not migrate / refactor off entity / needs investigation.

Use capability-first framing when scoping an extraction or defining service
boundaries. Use write-site classification when triaging individual code paths
within an extraction.

---

## Capability-first extraction

Service extraction should not optimize only for smaller buildable artifacts.
The north star is improving Faire's velocity and flexibility.

### Start from the business capability, not the entity

Instead of asking "which entities or tables are moving?", ask:

- What business capability are we extracting?
- Which service should own that capability?
- What command/query/event API should callers use?
- What invariants must hold after the operation?
- What data is owned, read, replicated, or delegated?
- What migration mechanics are temporary and how do we remove them?

### Capability framing examples

| Entity/table framing   | Capability framing                              |
| ---------------------- | ----------------------------------------------- |
| Move `DbBrandCustomer` | CRM owns updating brand-customer relationships  |
| Move shipment tables   | Shipping owns shipment purchase and tracking    |
| Move Top Shop entities | Brands owns Top Shop enrollment and eligibility |

### Capability implementation shape

A capability implementation has five parts:

1. **Command/query contract** — stable caller-facing API using tokens, value
   objects, request/response DTOs, and explicit business concepts.
2. **Application service** — orchestrates the operation: validate, load state,
   apply rules, write, emit effects, return result.
3. **Domain/value logic** — small domain objects, value objects, or pure
   functions encoding business rules.
4. **Persistence adapter / repository** — the only layer that knows how to
   load/save `Db*` entities. During migration this can still use Hibernate and
   the monolith DB.
5. **Side-effect adapter** — explicit events, jobs, emails, vendor calls, or
   downstream service calls.

A capability boundary is doing its job when:

- Callers depend on the capability interface, not `Db*` entities.
- Persistence is behind an adapter.
- ORM entities do not leak outward.
- Side effects are visible where practical.
- Migration mechanics are isolated inside the implementation.

### Paved-road maturity ladder

Every extraction should follow these steps. Each step produces a small artifact
that is both human-reviewable and machine-consumable.

| Step                           | Question                                                                         | Output                                                                                   |
| ------------------------------ | -------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------- |
| 0. Identify capability         | What business capability are we extracting?                                      | One-page extraction brief: owner, entrypoints, reads/writes, invariants, expected payoff |
| 1. Define business API         | What API should future callers use?                                              | Commands, queries, events, request/response DTOs, ownership map                          |
| 2. Prefactor in monolith       | Can callers use the future service-shaped API before anything moves?             | In-process capability API; old callers delegate to it                                    |
| 3. Define consistency boundary | Which writes must be atomic, and which effects can be RPC/events/read models?    | Transaction decomposition table                                                          |
| 4. Extract capability slice    | Can the capability run in the target service while DB ownership is still shared? | Target service executes endpoint/job/API; monolith delegates or traffic-splits           |
| 5. Move source of truth        | Can the service own the data for this capability?                                | Service is authoritative writer; monolith reads via RPC or replicated view               |
| 6. Cleanup audit               | Is the old complexity gone?                                                      | Migration guards removed; `*-migrating` state resolved; docs updated                     |

### Transaction decomposition table

Every capability extraction should include one:

| Current transaction item       | Capability owner  | Must be atomic with command?        | Future mechanism  |
| ------------------------------ | ----------------- | ----------------------------------- | ----------------- |
| Create/update primary entity   | Owning service    | Yes                                 | Local transaction |
| Validate external state        | Other service     | No, but may be needed before commit | RPC or read model |
| Update another domain's state  | Other service     | Usually no                          | Event or RPC      |
| Send email/job/vendor call     | Side-effect owner | No                                  | Outbox/event/job  |
| Update denormalized read model | Reader service    | No                                  | Replication event |

### Definition of done

An extraction is complete when the old complexity is gone:

- No monolith write path remains for the capability.
- No `DbEntity` / `WriteSession` crosses the service boundary.
- Source-of-truth settings are deleted or have a scheduled deletion plan.
- `*-migrating` code is folded into the service or has an explicit owner/date.
- Duplicated tests are removed or converted.
- Read-only views have a stated permanent/temporary status.
- The capability can be changed without monolith changes.

---

## Write-site classification

For each code path that writes to the entity being extracted, classify it into
one of four categories.

### Migration categories

| Category                | Action                                                     |
| ----------------------- | ---------------------------------------------------------- |
| **Migrate**             | Move to the new service                                    |
| **Do not migrate**      | Leave in monolith; RPC to entity service for the write     |
| **Refactor off entity** | The property doesn't belong on this entity; fix data model |
| **Needs investigation** | Cannot decide quickly; flag for deeper review              |

### Classification dimensions

Evaluate each write site on three dimensions and combine them.

#### 1. Domain fit

Does the write logically belong in the entity's service?

- **Strong fit:** Modifies core identity or configuration properties (name,
  state, settings, owner, tags). These define what the entity _is_.
- **Weak fit:** Modifies properties that serve another domain (commission
  rates, fulfillment status, shipping lead times). The property exists on this
  entity for convenience, not because it's the natural owner.
- **Cross-cutting:** Cache invalidation, version bumps, redaction. Not
  domain-specific; doesn't need to migrate.

#### 2. Dependency entanglement

How coupled is the write path to external services? Inspect the constructor
injection of the enclosing class.

- **Low (0-3 external service deps):** Operates primarily on the entity
  itself with minimal orchestration. Easiest to migrate.
- **Medium (4-7):** Orchestrates a few services alongside the entity write.
  Evaluate whether those dependencies would also move or need RPC bridges.
- **High (8+):** Coordinator touching many systems. Moving it drags a large
  dependency graph.

Beyond the count, check for:

- Side effects in other domains (email, Slack, order cancellations, access
  token revocation)
- Calls into fundamentally different domains (payments, shipping, fraud)
- Non-obvious triggers (DynamoDB change-stream consumers, Hibernate event
  listeners)

#### 3. Fan-in

How many callers reach this write site?

- **Single caller:** Low-risk mechanical migration. Quick win.
- **Few callers (2-4) in the same domain:** Standard migration scope.
- **Many callers across domains:** Shared write path. High-impact but
  complex — treat as a dedicated migration effort.

### How to combine the dimensions

Strong domain fit + low/medium entanglement → **migrate**.

Weak domain fit regardless of entanglement → **do not migrate**. The write
stays in the monolith and RPCs to the entity service.

Property fundamentally misplaced on this entity → **refactor off entity**.
The data model should change regardless of service extraction.

Cannot decide in ~15 seconds, ambiguous domain fit, or unclear dependency
scope → **needs investigation**.

### Quick heuristics

- Code inside the entity's own service module starts as "migrate" or "needs
  investigation." Code outside starts as "needs investigation."
- Class name contains a different domain (Shipping, Payment, Commission,
  Fulfillment) → lean "do not migrate."
- Backfills and cache-update jobs are self-contained → easy to migrate even
  if they're technically outside the service module.
- If required RPC infra already exists, the bar to migrate is lower.
- If the functionality will eventually move to a _third_ service (e.g. a
  shipping service), building the RPC bridge now may be worthwhile.

### Common patterns

**Easy migrations** (single-caller, low-entanglement, strong fit):

- Entity factory / creation service
- Tag management
- State transition manager
- Owner relationship manager
- Terms of service acceptance
- Minimum / region constraint management

**Complex migrations** (wide fan-in, many dependencies, but strong fit):

- Main CRUD service — dominant write path with many callers across
  onboarding, admin, fraud, activation. Migrate as its own dedicated effort.
- Onboarding service — touches many fields, orchestrates sub-services.

**Do not migrate** (weak fit or different domain):

- Commission/payout services — how brands get paid, not brand identity.
- Fulfillment admin service — coupled to brand orders and fulfillment info.
- Lead time correction service — shipping domain, not brand domain.
- Deactivation service — many side effects in payments, marketing, access
  control; high entanglement.

**Refactor off entity** (property doesn't belong here):

- Commission rate fields → payment instrument or agreement entity
- Fulfillment status fields → fulfillment/shipping entity
- Lead time fields → shipping domain entity
- Version/cache bumps → cross-cutting, not domain-specific

---

## Extraction tenets (Faire)

1. **Deploy early, deploy often.** Frequent integration catches issues early.
2. **Make incremental progress.** Ship stepwise improvements to realize gains
   and learn as you build.
3. **Learn to read before you write.** Serve reads from the new service before
   handling writes. Use read splitting or dark reads for tuning without
   customer impact.
4. **Minimize extraction duration.** Extractions increase complexity during
   transition; shorten that window.
5. **Match behavior 1:1.** Do not change functionality as it moves unless
   platform-required. Reuse code between services.
6. **Staff a minimum viable team.** At least 3 full-time engineers with a
   dedicated DRI.

## Faire service extraction lifecycle

For full reference see the
[New Service / Service Extraction Guide](https://www.notion.so/faire/New-Service-Service-Extraction-Guide-db32d74de24141cf975adee89479d25c).

1. **Proposal and impact assessment** — lightweight doc covering what the
   service is, what problems it solves, and expected impact. Answer "should we
   do it?" and "when?"
2. **Design and discovery** — detailed design docs defining service
   boundaries, data ownership (owned vs. replicated vs. fetched), and
   milestones.
3. **Build and deploy** — service setup (Gradle, Misk, Terraform, k8s),
   shared-DB phase, refactor-extract-repeat loop, parallel development
   coordination, test replication, launch readiness (monitoring, alerting,
   on-call, Launch Readiness Review), gradual rollout, and data migration.
4. **Assess impact and re-evaluate** — measure realized impact against
   proposal goals after each milestone.

## Reference

- [Capability-First Service Extraction Strategy](https://www.notion.so/faire/Capability-First-Service-Extraction-Strategy-36c2efb5c25a8104b116ce347a58205c)
- [New Service / Service Extraction Guide](https://www.notion.so/faire/New-Service-Service-Extraction-Guide-db32d74de24141cf975adee89479d25c)
- [Service Extraction Strategy 2026](https://www.notion.so/faire/Service-Extraction-Strategy-2026-2712efb5c25a802aabf7e3acbff3def1)
- [Service Extraction: Data Migration Guide](https://www.notion.so/faire/Service-Extraction-Data-Migration-Guide-3422efb5c25a81e28988d6f70e4189a7)
