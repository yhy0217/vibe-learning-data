---
name: create-event-logging
description: >
  Backend analytics event logging for impressions, surface containers, and backend-emitted events.
  Start here to add, explain, or fix backend logging. Not Datadog logging or
  metrics.
user-invocable: true
metadata:
  product_area: IMPRESSION_LOGGING
  id: 88c6f43d-6e4f-43e5-ba57-86805a72479b
  version: 2
---

# Backend Event Logging at Faire

Backend event logging records what the backend served and what changed as a result. It feeds the
canonical impressions datasets — VPC, the long-term destination, and CPI, which is being migrated
off but still live — plus retrieval and ranking model training, experiment metrics, and revenue
attribution. None of it can be backfilled: a missing impression is gone, and a container value that
disagrees between rows silently orphans the data.

## Where to go

| The work                                                        | Skill                                                                |
| --------------------------------------------------------------- | -------------------------------------------------------------------- |
| Products served on a surface                                    | `create-event-logging-product`                                       |
| Brands served on a surface                                      | `recordBrandTiles` with a `BrandSurfaceContainer` value              |
| Both on one surface                                             | both recorders, sharing one data fetch                               |
| A state change worth reporting (cart, board, follow, lifecycle) | "Backend-emitted events" below                                       |
| Operational diagnostics for on-call                             | `logging` skill (`Logger`, `SlowLogger`, `Invariant`) — not this one |
| A count, latency, or gauge                                      | `metrics` skill — not this one                                       |

Clients log what reached the screen: component impressions and taps. The backend logs mutations,
because it writes the database and so has the most reliable view of what happened, plus the
served-data context behind them — the candidate set, its order, and data too expensive to ship to
clients. A client-logged impression still needs the backend to publish the container definition and
the identifiers the client joins on.

## The shared model

The backend logs containers, not pages: a `*SurfaceContainer` names one container on a surface, and
a `*ContainerVariant` separates containers that look identical but hold different content.
Attribution rests on two IDs, one per data fetch and one per candidate; the sub-skill you land on
shows which calls carry them.

One data fetch means one impression request. Record it on the top-level server hop, list every
container it will serve, and pass the witness it returns to every recording call — including when
those containers span both the product and brand paths, which is the case neither sub-skill sees on
its own.

Two references hold the shared detail, and the sub-skills point back to them:

- **`references/ui-hierarchy.md`** — what each level means, the naming rules CI enforces, and how to
  add or retire a value. Read it before touching any of these enums.
- **`references/identifiers.md`** — each identifier, the join it exists to support, and who owns it.
  Read it when wiring attribution or when a downstream join comes back empty.

## Backend-emitted events

An event the backend writes on its own — a setting changed, a mutation succeeded, a lifecycle step —
has no client in the loop. It goes either into the shared PETE events stream, through
`EventRecorder.recordPeteEvent(..., clientInitiated = false)`, or into a dedicated stream of its own.
Answer three questions before picking:

1. **Does PETE support every feature the event needs?** If it needs functionality unique to it, and
   not broadly useful to other PETE events, give it its own stream.
2. **Does its data model match PETE's?** Most of the common PETE fields plus a few custom ones fits
   PETE. Many custom fields, or few of the common ones, fits a separate stream — setting assignments
   are the standard example.
3. **How will Data Science query it?** If it is only ever analyzed on its own, putting it in PETE
   makes every query filter it out of the far larger shared events table. If it is combined with
   other events and needs the same enrichment (session data is added before events land in
   `canonical.events`), PETE fits.

Most existing dedicated streams exist because of one of these, so an event that fails any of them
probably belongs in its own. Query efficiency on the Data Science side matters too; check the query
pattern with whoever will consume the data. Two costs of PETE apply to a backend-emitted event in
particular:

- the key has to be registered in the S3-backed event-schema registry first, and `RealEventRecorder`
  drops unregistered keys with only a warning;
- its custom fields are an ordered list of strings, so nothing checks them at compile time.

For a dedicated stream, follow `SettingAssignmentKinesisRecorder` in `core/core-settings` or
`ProductInformationSectionsKinesisRecorder` in `layout/layout-migrating/layout-migrating-pdp`: a
`BatchedKinesisFirehoseRecorder` subclass, a `KinesisRecord` data class, a stream-name constant in
`KinesisFirehoseClient`, and skipping perf dark reads. The delivery stream itself is provisioned
outside this repo; the constant only names it.

Whichever path, record after the transaction commits, and only when the state actually changed, so
retries and no-op writes don't double-count.

SDUI `LoggingAction`s (`onView`, `onClick`) are the client logging, with the backend only attaching
the event. That is the right path for what reached the screen, not for a backend outcome.

## Testing what was recorded

Assert on the records the code wrote, never only on the response. A response assertion proves the
backend attached a `LoggingAction` for a client to fire; it does not prove anything was logged, so
name such a test for what it checks.

| Path             | Read the records from                                            |
| ---------------- | ---------------------------------------------------------------- |
| Untyped PETE     | `TestEventRecorder` (`allRecordedEvents`, `pollForEventRecord`)  |
| Dedicated stream | `FakeKinesisFirehoseClient.getRecordsOrEmpty(<stream constant>)` |
| Impressions      | `ImpressionTester` — see `create-event-logging-product`          |

Cover the negative cases on the same records: nothing recorded on an unchanged write, a refused
write, or while the rollout is off.
