---
name: kotlin-hibernate
description: Use when writing or editing code that involves Hibernate entities (DbEntity subclasses), database queries, or sessions.
paths:
  - "**"
metadata:
  id: 7cb54aa2-addd-40fa-9aef-a8c3453712d6
  version: 6
  product_area: DATABASE
---

# Hibernate Conventions

## Critical Rules (always apply)

- Variables of DbEntity types MUST use the `db` prefix: `dbProduct`, `dbBrandCustomer`
- Always call `session.update(dbEntity)` after modifying entity fields
- Do not perform any work in the default constructor (Hibernate calls it when loading entities from the DB). Property initializers and `init` blocks run in it too, so never write `var id: Id<DbX> = Id.generate()`. Generate the id in the non-default constructor, or, for a `DbReplicatedEntity`, which the replication framework also instantiates, in an overridden `initialize(session, event)`
- Map relationships via entity reference (`var retailer: DbRetailer`), never via shadow ID (`var retailerId: Id<DbRetailer>`)
- Relationships are modeled in application code and entity references only; do not add database-level foreign key constraints unless explicitly requested.
- `transactor.callPrimary`/`callPrimaryReadOnly` default to `RETRY_TWICE` and already retries a variety of exceptions failures. Never hand-roll a retry loop around a transactor call; pass a different `TransactionRetryStrategy` instead.
- Read-only work that tolerates replica lag (listing, fan-out, dispatch, reporting) uses `transactor.callReplicaReadOnly`. Use `callPrimaryReadOnly` only when the read must see a write that just committed, or decides a write. Don't copy the choice from neighbouring code. This applies to MySQL and CockroachDB alike; on CockroachDB, `callReplicaReadOnly` serves follower reads (a few seconds stale) only when `CRDB_ENABLE_FOLLOWER_READS_ON_REPLICA_CONNECTION` is on (off by default); use `callFollowerReadOnly` to force them.
- Entities whose table has `created_at`/`updated_at` extend `DbTimestampedEntity`; never set those fields by hand or pass `now` to set them. If the domain needs its own "last changed" marker, add a dedicated column instead of opting out of `DbTimestampedEntity`
- Create new entities through a nested `object Factory` (taking the `WriteSession` and returning `session.save(...)`), not a `companion object`
- Pass every value known at creation time through an entity constructor that assigns the fields in its body. Do NOT construct a bare entity and then assign its `var`s before or after `session.save`: insert listeners and events can see the property defaults. Setters remain the way to edit an entity loaded from the database. Detekt's `EntityFactoryShouldUseConstructor` flags this inside a `Factory`. See [styleguide/kotlin/hibernate.md](../../../styleguide/kotlin/hibernate.md#factories).
- Don't write a no-argument constructor: the Kotlin no-arg plugin generates the one Hibernate needs, and Kotlin code can't call it. It skips property initializers, so don't rely on one for a field Hibernate doesn't load (e.g. `@Transient`). When the entity has a `Factory`, make its constructor `internal`, not `private`, so the module's factory and tests can call it but other modules go through the factory. Detekt's `EntityConstructorsShouldBeInternal` enforces this for entities with a `Factory`.
- `@Version` is present on most entities to satisfy the `EntityClassMustHaveVersionOrBeImmutable` detekt rule. It does not obligate you to handle optimistic-lock conflicts in application code.

## Full Guidance

Read these files for comprehensive conventions:

- `styleguide/kotlin/hibernate.md` — entity initialization, top-level annotations, timestamps, factories, shadow ID anti-pattern, equality checking, editing entities, ID generation
- `styleguide/kotlin/naming.md` — the `db` prefix rule and other naming conventions
- `styleguide/kotlin/dependency-injection.md` — constructor vs field injection rules

## Query Classes

When creating `*Queries` objects for entities with a **token primary key**, extend `EntityWithTokenQueries<Entity, TokenType>` to get `findByToken`, `findByTokenOrNull`, `findByTokens`, and related token methods for free. **Do not implement these methods manually** — they are provided by the base class. See the `kotlin-queries` skill for base class selection and query conventions.
