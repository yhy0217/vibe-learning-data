---
name: convert-job-to-multi-database
description: >
  Convert an MqJob to execute in the same database that it was triggered from. Use when a job must
  "act on the row that was just written" in a service that binds more than one database (MySQL and
  CockroachDB) or when asked to make a job multi-database aware, source-stamp a job, or route a job
  to its source database.
paths:
  - "**/src/main/**/*Job.kt"
user-invocable: true
metadata:
  product_area: DATABASE
  id: 32615fd1-f125-4ef5-b4f6-424f122bb758
  version: 12
---

# Convert a job to source-database routing

A `DatabaseSourcedMqJob` carries the `DatabaseType` its publishing transaction committed to. The handler
uses `JobDatabaseRouter.withSourceDatabase(job) { transactor -> ... }` to act on that same database.
This skill converts one existing job. It does not decide routing by key or by entity ownership; see
"Qualification gate" step 4.

Library (all already in the repo):

- `com.faire.core.jobqueue.DatabaseSourcedMqJob` (`core-jobs-api`): marker interface with
  `val sourceDatabaseType: DatabaseType?`.
- `com.faire.persistence.JobDatabaseRouter` (`core-persistence`): `withSourceDatabase(job) { transactor -> }`.
- `com.faire.persistence.DatabaseSourcedJobsPreprocessor<J>` (`core-persistence`): base class for a
  `JobsPendingPublishPreprocessor` whose job is a `DatabaseSourcedMqJob`.
- `com.faire.persistence.TestJobDatabaseRouters` / `TestJobDatabaseRouterModule` (`core-persistence`
  testFixtures): build a router bound to only the databases a test chooses.

Canonical conversion: `EntityChangedEventJob` / `EntityChangedEventJobHandler` /
`EntityChangedEventJobPreprocessor` in `core/core-events`, with the publish site in
`EntityChangedEventPublishingSupport`. Read those files for the end state of steps 1 to 5.

## Routing semantics (do not change)

| `job.sourceDatabaseType`  | Handler runs against                                                                                                                                                                                                     |
| ------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `null`                    | The service's default (unqualified) `Transactor`. Covers in-flight messages published before the field existed and services that never stamp it.                                                                         |
| Bound in this service     | That database's `Transactor`.                                                                                                                                                                                            |
| Not bound in this service | Throws `IllegalStateException` with the exact message `"<JobSimpleName> is stamped <DatabaseType> but that database is not bound in this service; available: [<bound types>]"`. The queue retries and then dead-letters. |

Throwing on an unbound type is deliberate. A `MYSQL`-stamped job arriving in a CRDB-only service means
the publisher and consumer disagree about where the row lives; reading any other database would return
stale or missing rows. Never add a fallback.

## Qualification gate

Run these checks in order against the actual code. On the first failure, stop, print the stop message,
and do not make any code change. Do not proceed past a failure. Replace every angle-bracket placeholder
in a stop message with what you found in the code; `<file:line>` is the repo-relative path and line
number of the offending site.

1. **Job shape.** The job is a Kotlin `data class` implementing `MqJob`, serialized by Gson (the normal
   `AmazonSqsQueueConfig` path). Stop if it is a proto message, a wrapper around another service's
   payload, or not an `MqJob`.
   - Stop message: `Job <Name> is not a Gson-serialized MqJob data class; this skill does not apply.`
2. **Same service.** Every publish site and the handler live in the same deployed service (same
   top-level project or its `*-migrating` modules that ship together). Stop if the job crosses a service
   boundary.
   - Stop message: `Job <Name> is published by <service A> and handled by <service B>; source-database routing only works within one service.`
3. **Publish site has a session.** Every publish site is inside a `WriteSession` (directly in the
   transaction, or in `session.addPostCommitTask { }` on that session), so `session.databaseType` is in
   hand. A publish site has a session when the enclosing function takes a `WriteSession` parameter,
   the publish is inside `session.addPostCommitTask { }`, or the call is inside a
   `transactor.callPrimary { session -> }` block (or one of the `runOn*` / `runBulk*` variants). Stop if
   none of these hold, for example a web action, cron/task, another job handler, or an event consumer
   with no session.
   - Stop message: `Publish site <file:line> has no WriteSession; there is no source database to stamp.`
4. **Handler touches only rows the publishing session resolved.** List every entity the handler loads,
   writes, or publishes inside `handle()` (include entities loaded or written in any private helper
   called directly or transitively from `handle()`). Each one must have been loaded or written in the
   publishing session and be identified in the job payload; looking those rows up by primary key is
   fine, and read/write enforcement on the publishing side already validated them against the source
   database. Stop if the handler resolves any other entity (parents or children it discovers itself,
   lookups by owner or foreign key, unrelated tables), because those rows may live in a different
   database from the publishing session. Such handlers need key-resolved routing at handle time
   (`ServiceMigrationConfiguration.withDatabaseRouting`, `BucketedMigratingEntityRouter`), not
   source-database stamping.
   - Stop message: `Handler <Name> also resolves <entity> at <file:line>, which the publishing session did not load or write; it needs key-resolved routing at handle time, not source-database stamping.`
5. **Handler is not already routed.** The handler and its callees do not call
   `DatabaseSelector.setDatabase`, `withDatabaseRouting`, `MigratingEntityRouter`, or
   `BucketedMigratingEntityRouter`. Stop if they do.
   - Stop message: `Handler <Name> already routes via <mechanism> at <file:line>; adding source-database routing would conflict.`
6. **Every DB touch flows from the routed transactor.** Inside `handle()`, every database access uses the
   `Transactor` (or a `Session` opened from it) that the handler will receive from the router. Stop if
   any callee reachable from `handle()` — direct or transitive — declares an injected
   (constructor-level) `Transactor` or `MultiTransactorUtil` field and uses it inside a code path
   reachable from `handle()`. List each such callee class name and the field it injects. Passing a
   `Transactor` or `Session` as a method parameter is fine.
   - Stop message: `These callees inject Transactor directly and would ignore the routed database: <Class.field, ...>. Refactor them to accept a Transactor/Session first.` Do not make any code change.
7. **No conflicting field.** The job has no existing database-type field with a **non-null** default
   (e.g. `val databaseType: DatabaseType = DatabaseType.MYSQL`). Stop if it does; Gson fills that default
   into in-flight messages and it needs a two-step wire migration first.
   - Stop message: `Job <Name> already has <field> with a non-null default; a two-step migration is required before converting.`

Single-database services qualify. The field is null-safe and a `MYSQL`-stamped job in a MySQL-only
service resolves to the `MYSQL` binding that `MySqlTransactorModule` registers.

## Steps when qualified

1. **Job.** Implement `DatabaseSourcedMqJob` and add
   `override val sourceDatabaseType: DatabaseType? = null` as the **last** constructor parameter. Keep the
   null default; never give it a non-null default.
2. **Publish sites.** At every publish site pass `sourceDatabaseType = session.databaseType` using a named
   argument. For post-commit publishes, capture `session.databaseType` from the session the task was
   added to.
3. **Pre-publish suppression and coalescing.** Trace every path leading to `jobPublisher.publish`,
   including callers and helpers, and search for Redis/cache-backed throttling, deduplication,
   idempotency, debounce, or "already requested" checks that can skip publishing. Also inspect any
   in-memory key used before the `JobsPendingPublishPreprocessor`.

   Any key that can suppress or combine jobs must include `session.databaseType` alongside the
   existing logical identity. A database-agnostic key can cause a request from one database to mark
   the key and silently suppress the corresponding job for the other database before the
   database-aware preprocessor sees it. Use the same captured database type for both the suppression
   key and the job payload. Do not rely on a preprocessor partition to repair an earlier suppression.
   `ThrottledOutOfBandParentEntityVersionBumper.CacheKey` is the reference implementation.

   If changing a serialized cache key, inspect its TTL and rollout behavior. Short-lived throttle
   entries normally allow an in-place key-shape change: mixed-version pods may briefly publish
   duplicates, which is safer than suppressing a required job. For long-lived keys, durable
   idempotency records, or uniqueness constraints, stop and propose a compatibility rollout before
   editing.

4. **Handler.** Inject `JobDatabaseRouter` and wrap the body:

   ```kotlin
   override fun handle(job: MyJob): JobRun = jobDatabaseRouter.withSourceDatabase(job) { handleInternal(job, it) }

   private fun handleInternal(job: MyJob, transactor: Transactor): JobRun {
       ...
   }
   ```

   Keep the split into a public wrapper and a private `handleInternal(job, transactor)`: moving the
   body into the lambda would turn every `return JobRun.*` into `return@withSourceDatabase`.

   Replace any use of an injected `Transactor` inside the handler with the provided one. Search the
   handler class for remaining references to the injected `Transactor` or `MultiTransactorUtil` field.
   If no other method or constructor body references the field, remove the constructor parameter and
   its field declaration. If other methods still use it, leave it and list those methods in the PR
   description under a "Follow-ups" heading. Route
   every other method that needs the job's database (for example `getProductArea`) through the router
   the same way. Do not open a `DatabaseSelector` scope inside the router; if the handler already
   opens one, leave it as is.

5. **Preprocessor (only if a `JobsPendingPublishPreprocessor<MyJob>` exists).** Change the superclass to
   `DatabaseSourcedJobsPreprocessor<MyJob>()`, rename `prepublish(jobs)` to
   `prepublishForDatabase(databaseType, jobs)`, drop any grouping by `sourceDatabaseType` the body did
   itself, and pass `sourceDatabaseType = databaseType` into every job the body constructs. The body is
   otherwise unchanged.
   Changing the superclass is required, not optional: `ServiceBindingTest` in every Misk service fails
   if a `JobsPendingPublishPreprocessor` whose job is a `DatabaseSourcedMqJob` does not extend
   `DatabaseSourcedJobsPreprocessor`. Once it does, the compiler forces the rename because `prepublish`
   is `final`. The monolith (`backend/`) does not run `ServiceBindingTest`; there the compiler is the
   only enforcement, so double-check the superclass change landed.
6. **Tests.** Add the mandatory tests from [references/test-templates.md](references/test-templates.md):
   - (a) Gson: a legacy payload without the field deserializes to `sourceDatabaseType == null`; a job
     stamped `CRDB` round-trips.
   - (b) Routing: a null-stamped job is handled against the default transactor; a job stamped with a
     database the test does not bind throws `IllegalStateException` naming the job class and the bound
     databases.
   - (c) Preprocessor: jobs with different `sourceDatabaseType` are never combined. Only when step 5
     applied.
   - (d) Pre-publish suppression: when step 3 finds a throttle/deduplication/coalescing key, prove that
     the same logical job identity and version on `MYSQL` and `CRDB` produces one job for each
     database, while repeated requests within one database are still suppressed.
7. **Existing tests and fixtures.** Update every test or fixture that constructs the job with named
   arguments. Do not add a non-null default to the job to make them compile.
8. **Validate.** Run the module's unit and component tests, the owning service's `ServiceBindingTest`,
   and the repo's lint (detekt via Bazel) on the changed modules. Use the `run-bazel` skill for command
   selection.

## Operational note

Include this in the PR description when converting a job:

Stamped jobs are only handled by a service that binds the stamped database. A deploy that **adds** a
binding self-heals through queue redelivery. A deploy that **removes** a binding must first drain the
queue of jobs stamped with that database, otherwise those jobs dead-letter. A CRDB-primary service that
installs `MySqlDefaultCustomTransactorModule` binds `MYSQL` for jobs only when
`registerAsMysqlTransactorForFrameworks = true`.

## Out of scope

Do not do any of the following as part of this skill; report them as follow-ups if you notice them:

- Choosing the database by entity key or rollout setting (transaction routing).
- Opening or changing `DatabaseSelector` scopes.
- Changing how the queue, SQS config, or DLQ is set up.
