# client

Implements a backfila client for backend. This registers the service with backfila and provides endpoints for backfila
to call into your backend to run the backfills.

## Moving or Renaming Backfills

Backfila registers each backfill under its fully-qualified class name, and every run keeps the name it was created
with. Batches of a running, paused or scheduled run are sent to this service under that stored name, so a run created
before a move or rename fails with `UnknownBackfillException` unless the new class declares its old name.

Declare every previous fully-qualified name with `@MovedFrom` on the moved or renamed backfill:

```kotlin
@MovedFrom("com.faire.old_package.FooBackfill")
class FooBackfill ...
```

When a requested name is not registered, `MovedBackfillFallbackBackend` runs the single registered backfill that
declares it. If no backfill, or more than one, declares the name, the run fails as before, so a run for a deleted
backfill is never redirected to an unrelated backfill that happens to share its simple name. Keep the annotation until
no run created under the old name can still be running, then delete it.

A move or rename still changes the name in new Backfila registrations, in the `rop` of logs, in the trace and metric
resource names (`BackfillOperator`, `BackfillRunMetric`, `BackfillWriteFootprintQueryInterceptor`), and in any setting
that lists backfill class names, such as `BACKFILA_DATABASE_THROTTLER_BACKFILL_NAMES`. Update dashboards, monitors and
those settings in the same change.
