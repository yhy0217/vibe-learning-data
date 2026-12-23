---
name: cerger-simple-table
description: >
  Implement a CerGer publisher and monolith hybrid consumer that replicate one
  simple table from an extracting service back to the monolith.
disable-model-invocation: true
metadata:
  product_area: SERVICE_EXTRACTION
  id: 36ccf3a0-1de8-4fc5-8e1b-e3398dc5fa44
  version: 8
---

# CerGer: replicate a simple table to the monolith

The extracting service owns writes to the table. The monolith keeps a replica
entity that a CerGer hybrid consumer materializes from the service's event.
While MySQL is still the source of truth, events default
`performCerReplication = false` and the consumer persists replica rows only
when the flag is true.

Framework:
[CerGer Framework Guide](https://app.notion.com/p/faire/CerGer-Framework-Guide-3b52efb5c25a802a91c7e9dca5493db0).

## Parameters

| Parameter         | Description                           |
| ----------------- | ------------------------------------- |
| `$SERVICE`        | Extracting (owning) service           |
| `$TABLE`          | MySQL table being replicated          |
| `$WRITER_ENTITY`  | `$SERVICE` Hibernate entity (writer)  |
| `$REPLICA_ENTITY` | Monolith Hibernate entity (replica)   |
| `$EVENT`          | Kafka event published for each change |
| `$TOKEN_TYPE`     | Token type of the table's primary key |
| `$PRODUCT_AREA`   | `ProductArea` that owns the consumer  |

Snippets below use `DbWidget` / `DbReplicatedWidget` / `WidgetEvent` /
`WIDGET` as stand-ins.

## When this applies

Use this playbook when all of the following hold. Otherwise the table needs a
different design (side-effect consumer, multi-table PR, or no replication).

- One table with a token primary key; links to other tables are tokens.
- `$SERVICE` is the only writer; the monolith reads.
- Replica writes need no side effects (no parent version bumps, cache
  invalidation, or job fanout).
- The table does not have to move together with sibling tables.

## Choose the PR plan

Inspect where `$WRITER_ENTITY` is Hibernate-registered, then confirm the plan
and parameters with the user before editing.

- Registered only by `$SERVICE` → one PR: **CerGer**.
- Also registered by the monolith (typically through the service's
  `*-migrating` entities module) → two PRs: **Unplug**, then **CerGer**.

## Target structure

`$WRITER_ENTITY` and `$REPLICA_ENTITY` are independent concrete `@Entity`
classes that share `@Table(name = "$TABLE")`. Each declares its own mapped
fields. Monolith reads, queries, and resolvers use `$REPLICA_ENTITY`.

| Piece             | Location                                                                                                  |
| ----------------- | --------------------------------------------------------------------------------------------------------- |
| `$EVENT`          | The service's events module (`events/events-<service>`)                                                   |
| `$WRITER_ENTITY`  | `$SERVICE` main module; registered only in the service's entities module                                  |
| Publisher bind    | A service-only CerGer Guice module, installed from the service's common module                            |
| `$REPLICA_ENTITY` | A monolith-loaded persistence module for the reading domain; registered in its entities module            |
| Consumer + module | A monolith-only module under `backend/` (Bazel visibility `//backend:__subpackages__`)                    |
| `source_version`  | Monolith MySQL migration in `backend/backend-database/src/main/resources/db/migration/com/faire/backend/` |
| Fixture helpers   | New file in the `$SERVICE` client `testFixtures` package that holds its `ServiceEventFixture` helpers     |

Event — business columns only; Hibernate timestamps (`createdAt`, `updatedAt`)
stay on each entity and are assigned on insert:

```kotlin
@EventStreamName("widget_events")
data class WidgetEvent(
    override val token: Token<WIDGET>,
    override val version: Long,
    val name: String,
    override var performCerReplication: Boolean = false,
) : GerCerVersionedEntityEvent, ExposedEntityEvent<WIDGET> {
    override fun shardingKey(): String = token.id
}
```

Writer — keep its existing migration interfaces; any `sourceVersion` they
declare stays `@Transient`:

```kotlin
class DbWidget internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<WIDGET>,
    CerGerPublishableEntity<WidgetEvent> {

    @Column
    @Version
    override var version: Long = 0
        protected set

    override fun getEvent(wireAdapter: WireAdapter) = WidgetEvent(
        token = token,
        version = version,
        name = name,
    )
}
```

Publisher bind — the only Kafka publisher registration for `$EVENT`:

```kotlin
install(CerGerPublishableEntityModule<DbWidget>())
```

Replica — maps `source_version` and copies the event's business columns:

```kotlin
@Entity(name = "replicated_widgets")
@Table(name = "widgets")
class DbReplicatedWidget internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<WIDGET>,
    DbReplicatedEntity<WidgetEvent> {

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: WidgetEvent) {
        name = event.name
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: WidgetEvent) {
        token = event.token
    }
}
```

Consumer and its Guice module — production and tests install the module:

```kotlin
@Singleton
class ReplicatedWidgetEventConsumer @Inject constructor() :
    GerCerBatchReplicatedExposedEntityEventConsumer<DbReplicatedWidget, WidgetEvent, WIDGET>() {
    override fun performSideEffects(session: WriteSession, events: Collection<WidgetEvent>) = Unit
}

object ReplicatedWidgetEventConsumerModule : KAbstractModule() {
    override fun configure() {
        install(
            BatchEventConsumerModule.create<ReplicatedWidgetEventConsumer>(
                batchSize = 100,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.$PRODUCT_AREA,
            ),
        )
    }
}
```

## PR: Unplug

Ship this first when the monolith still maps `$WRITER_ENTITY`. No event
changes, publisher, consumer, or `source_version`.

1. Move `$WRITER_ENTITY` into the `$SERVICE` main module, register it only in
   the service's entities module, and delete the old copy from the
   `*-migrating` module so exactly one class has that FQN.
2. Add `$REPLICA_ENTITY` with its own `Factory.create`, copying the writer
   `Factory.create` parameters.
3. Retarget monolith reads to `$REPLICA_ENTITY`, keeping each query's current
   fetch shape.
4. Monolith tests seed rows with `$REPLICA_ENTITY.Factory.create`. The writer
   keeps its factories for `$SERVICE` and its RPCs.

## PR: CerGer

1. Shape `$EVENT` and `$WRITER_ENTITY` as above. `CerGerPublishableEntityModule`
   reads `@EventStreamName` at injector startup.
2. Add the publisher bind to the service-only CerGer module.
3. Add `source_version bigint NOT NULL DEFAULT '0'` to `$TABLE` in a monolith
   MySQL migration timestamped after the latest one on `main`. This column
   exists only in the monolith schema.
4. Map `sourceVersion` on `$REPLICA_ENTITY` and set it in `sync`.
5. Add the consumer and its Guice module; install the module from the reading
   domain's monolith Guice module. A new Bazel module needs no
   `detekt-baseline.xml` until it has suppressed findings.
6. Add `$EVENT` `ServiceEventFixture` helpers (create, get, update) in the new
   fixture file.
7. Delete `$REPLICA_ENTITY.Factory`. Monolith tests install the consumer
   module and seed rows by publishing `$EVENT` through `ServiceEventFixture`
   (fixture events replicate by default).
8. Consumer component test with `FairePersistenceTestRule` and
   `.withoutSchemaValidation()`: flag true writes the row, flag false leaves
   it untouched, a higher version updates, a stale version is ignored.

Out of scope: enabling GER, flipping `performCerReplication` to true, and
consumers with side effects.

## Done when

- [ ] `$WRITER_ENTITY` is registered only by `$SERVICE`; `$REPLICA_ENTITY` only
      by the monolith
- [ ] Writer and replica are independent concrete entities on `$TABLE`
- [ ] `$EVENT` has `@EventStreamName`, `token`, `shardingKey() = token.id`, and
      `performCerReplication = false` as its last field
- [ ] `$EVENT` carries business columns; timestamps stay on the entities
- [ ] `CerGerPublishableEntityModule<$WRITER_ENTITY>` is installed only by
      `$SERVICE`
- [ ] `source_version` exists only in monolith MySQL and is mapped only on
      `$REPLICA_ENTITY`
- [ ] One consumer Guice module is installed by production and tests
- [ ] `$REPLICA_ENTITY.Factory` is gone; monolith tests publish `$EVENT`
- [ ] Consumer tests cover the flag and version rules
