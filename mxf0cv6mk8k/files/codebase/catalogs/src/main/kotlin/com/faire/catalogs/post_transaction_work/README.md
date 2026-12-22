# Post-transaction work

This package owns the Catalogs storage and publish boundary for durable post-transaction work. The model comes
from the durable post-transaction work design for FD-340979 and replaces flows that previously depended on
`job_tickets` as a commit witness.

The core behavior is: application code writes work in the same database transaction as the business rows that make
that work valid, and workers claim only committed rows afterward. That keeps handler execution out of the pre-commit
window and makes retry/dead-letter state inspectable in `post_transaction_work`.

## Layers

The package is organized in two layers with explicit transaction dependencies:

- **Store** (`PostTransactionWorkStore`) operates at the JDBC `Connection` level. Every method takes an explicit
  `Connection` as its first parameter. The store does not open, commit, or roll back transactions. It is a low-level
  building block that can be called from any context that holds a JDBC connection.

- **Publisher** (`PostTransactionWorkPublisher`) operates at the Faire `WriteSession` level. It extracts the JDBC
  connection from the session via `session.doWork { connection -> ... }` and passes it to the store. This is the
  API that application code calls from inside a `transactor.callPrimary { session -> ... }` block.

The two-layer split exists so the store stays independent of Faire persistence abstractions and can be used
directly in low-level contexts (worker orchestration, migration tooling) while the publisher provides the
ergonomic API for transactional business code.

## Why explicit connections, not ambient transactions

The previous pattern in this codebase used `SqlDelightJdbcDriverFactory`, which joined the SQLDelight driver to the
current Faire `Transactor` thread-local transaction. That pattern has several drawbacks:

1. **Hidden coupling**: the store silently depends on a transaction being active on the current thread. Callers that
   forget to wrap calls in a `Transactor` block get opaque runtime failures instead of compile-time parameter errors.

2. **Non-obvious transaction boundaries**: when the store participates in a caller's transaction, the relationship is
   invisible at the call site. Explicit `Connection` passing makes the transaction scope visible in the code.

3. **Harder testing**: ambient-transaction stores require test infrastructure that manages thread-local state.
   The `TransactionalPostTransactionWorkStore` wrapper existed solely to bridge this gap. With explicit connections,
   the fake store ignores the connection parameter and the tester provides an `UNUSED_CONNECTION` proxy by default.

4. **Worker orchestration flexibility**: workers need short claim transactions that are separate from handler
   execution. Explicit connections make it straightforward to pass different connections for different phases
   without managing thread-local context.

Explicit connection passing trades one extra parameter for visible, testable transaction scope at every call site.

## Adding a queue

Define the queue once, next to its handler, and install it with one line in production and one line in tests:

```kotlin
@TagProductArea(ProductArea.MY_FEATURE_AREA)
internal object MyQueue : PostTransactionWorkQueueDefinition<MyPayload> by
PostTransactionWorkQueueDefinition.create<MyPayload, MyHandler>(
    queueName = "my-queue",
    claimLeasesSetting = MY_CLAIM_LEASES,
    handlerConcurrencySetting = MY_HANDLER_CONCURRENCY,
    shardSpace = PostTransactionWorkShardSpace(claimBuckets = 256),
    priority = PostTransactionWorkPriority.CRITICAL,
)

// production feature module
install(PostTransactionWorkQueueModule(MyQueue))

// test module, for injectors without the post-transaction work runtime: record published work...
install(TestPostTransactionWorkQueueModule.recording(MyQueue))
// ...or run the real handler once the publishing transaction commits
install(TestPostTransactionWorkQueueModule.dispatchingOnCommit(MyQueue))
```

The static values are fixed in the definition; the settings are re-read every poll cycle. `handlerConcurrencySetting` is
optional and only takes effect on queues with `subjectIsUnitOfWork`. `priority` defaults to `NORMAL`. The queue's owner
comes from `@TagProductArea` on the queue object (`MyQueue` above), and startup fails if it is missing. A queue whose
dynamic config needs more than one setting per value can pass a `dynamicConfig = { settings -> ... }` lambda instead.

## Type map

- `PendingPostTransactionWork` is the enqueue request. It contains queue name, claim bucket, optional subject,
  payload bytes, and the first `nextAttemptAt`.
- `PostTransactionWorkKey` identifies one row by claim bucket, queue name, and work id.
- `PostTransactionWorkItem` is the full persisted row used for reads, tests, debugging, and operator-facing state.
  It carries `createdAt` (stamped once on insert, immutable) and `updatedAt` (refreshed by every lifecycle write),
  both database-maintained, so a single row stays individually traceable — including `updatedAt - createdAt` as the
  end-to-end time it spent in the table — after it succeeds and leaves the hot claim path, until row-level TTL removes
  it (see [Retention](#retention)).
- `PostTransactionWorkClaimRequest` describes one worker polling attempt for a queue/bucket and claim window, and
  whether to serialize claims per subject.
- `PostTransactionWorkClaim` is the lease returned to a worker. Its `claimToken` must be supplied to `writeOutcome`,
  which prevents stale workers from overwriting a newer claim.
- `PostTransactionWorkOutcome` is the handler result: success, retry wait, or dead letter.
- `PostTransactionWorkStaleClaimException` tells callers their handler result arrived after the claim was lost.
- `PostTransactionWorkError` is structured failure metadata stored in `last_error` as JSONB via Gson.
- `PostTransactionWorkPayload` wraps raw bytes so callers cannot mutate payload snapshots after insertion or retrieval.

## Transaction model

Every store method takes an explicit JDBC `Connection`. Callers control the transaction lifecycle:

- Call `insert` (or the publisher's `publishEntityWork`/`publishWork`) inside the same transaction as the business
  mutation that makes the work valid.
- Call `claimDue` and `reclaimExpired` in short worker transactions that commit before handler execution starts.
- Run handler code outside a database transaction.
- Call `writeOutcome` in a new short transaction after handler processing completes.

## Lifecycle

1. Application code calls `publisher.publishEntityWork(session, ...)` inside a `transactor.callPrimary` block, passing
   a `PostTransactionWorkOrigin` that says why the work was published (see [Origins](#origins)).
2. The publisher validates the payload with core-validation's `ValidationExecutor`, the same `faire.validation` and
   `(.faire.common.tokenType)` rules endpoints enforce, and throws `IllegalArgumentException` on a violation so the
   caller's transaction fails instead of the worker dead-lettering the row. Payloads must not use `ownedToken`, which
   is checked against the caller's session; the publisher rejects it when the queue is bound. It then extracts the
   JDBC connection from the session and calls `store.insert(connection, ...)`.
3. The transaction commits, making the work visible to workers.
4. A worker calls `store.claimDue(connection, ...)` for pending or retryable rows whose `nextAttemptAt` is due.
5. The claim transaction commits, then the handler processes the payload outside a transaction.
6. If a worker dies, another worker calls `store.reclaimExpired(connection, ...)` after `claimExpiresAt`.
7. The handler calls `store.writeOutcome(connection, claim, outcome)` with the exact claim it processed.
8. `writeOutcome` succeeds quietly for the current owner or raises `PostTransactionWorkStaleClaimException`.
9. The row becomes `succeeded`, `retry_wait`, or `dead_lettered`; terminal rows leave the hot claim path, and a
   `succeeded` row is deleted about a day later.

Throughout this lifecycle the database stamps `created_at` on insert and refreshes `updated_at` on every state
transition (`CURRENT_TIMESTAMP`), so per-row timing stays inspectable in SQL while the row exists rather than only
through aggregate metrics. These are audit columns on the server clock; the injected application clock still drives
`next_attempt_at` and retry backoff.

A possible future direction is to drive the whole due/claim chain off the server clock instead: write `next_attempt_at`
as `CURRENT_TIMESTAMP + interval` and have `claimDue` compare against `CURRENT_TIMESTAMP` too, so scheduling has one
clock authority and is immune to app/DB skew. It's deferred, not rejected: it would rework the caller-supplied `now`
contract every store method shares today, and it trades away the precisely controlled clock that keeps the current
tests deterministic.

## Parallelism and coverage: claim leases and the scavenger

A queue's rows are spread across a fixed set of claim buckets (`PostTransactionWorkShardSpace`, set once per queue).
The claim-lease count splits those buckets into ownership slots (a bucket belongs to lease `bucket % claimLeases`), and
the cluster lease balancer hands the slots out across the service's worker pods, capping how many any one pod holds.
Each held lease's buckets are swept by exactly one pod, so raising `claimLeases` is the throughput knob: more slots
means more pods sweeping in parallel and a shorter poll cycle per pod. It scales with the fleet, so when many pods are
up, work is spread wide and picked up within seconds.

The gap is at the other end. The balancer sizes each pod's share against the number of live pods, and these leases can
only be held by pods that run the poll loop (the job-running tier). When the worker fleet scales below a queue's lease
count, say an overnight scale-down against a lease count tuned for daytime load, there are not enough worker pods to
hold every lease, so some slots stay unheld. Their buckets go unswept, and due work there languishes: its pickup latency
climbs from seconds to hours while the rest of the queue stays healthy. Autoscaling does not rescue it, because a
starved bucket does no work and so burns no CPU to trigger a scale-up.

The scavenger closes that gap. `PostTransactionWorkScavenger` runs on a single pod. It holds its own `leaseCount = 1`
lease, which any one pod can always cover, and sweeps the **entire** shard space on a slow cadence (30 s), reusing the
same `Worker.pollBucket` path as the owners. When the fleet is large the per-lease owners claim everything first and
the scavenger finds little; when the fleet is scaled down and some leases are unheld, the scavenger drains their
orphaned buckets within one cadence instead of letting the work wait hours. That decouples the two concerns: the lease
count stays a pure throughput knob for daytime parallelism, and coverage of every bucket is guaranteed by the backstop
no matter how far the fleet scales down.

Running the scavenger concurrently with a lease owner on the same bucket is safe (claims are atomic and per-subject
serialization skips a subject with a live claim, see [Claim safety](#claim-safety-for-subject-keyed-work)), so at worst
it does a little redundant claim work. Its workers dispatch serially (no handler pool) because the backstop is not the
throughput path; if it ever lags behind overnight accumulation, give its workers parallel dispatch.
The scavenger's claims are tagged `claimant = scavenger` on `faire.post_transaction_work.claim_outcome`, which counts
every claim it takes (reclaims of orphaned buckets included), so a sustained scavenger share of claims means lease
coverage is incomplete and the backstop is carrying the slack. `pickup_latency` carries the same `claimant` tag for the
wait of the newly-due rows.

## Retention

The table keeps unfinished work and dead-letters. Everything else leaves it:

- **Succeeded** rows stay about a day as a debugging window, then CockroachDB row-level TTL deletes them. The
  `ttl_expiration_expression` is `updated_at` plus one day for `succeeded` rows and `NULL` (never) for every other
  state, and the TTL job runs daily, so a row is gone one to two days after it succeeds. The "Completed durable work"
  log is the lasting record (see "Did the work for a subject run?" below).
- **Coalesced** duplicates are deleted when work is claimed (see [Coalescing](#coalescing-newest-wins-delete-the-rest)).
- **Dead-lettered** rows stay until the re-enqueue backfill revives them or an operator deletes them. They never
  expire: a dead-letter is work that never happened, and deleting it would hide that.
- Unfinished work and dead-letters in a queue the service no longer registers are never deleted automatically.
  During a deploy that adds a queue, older pods don't register it yet, so "unregistered" can just mean "not
  deployed everywhere". Retiring a queue includes deliberately deleting its rows.

No worker or backfill query reads succeeded rows: the claim, coalescing, backlog, and dead-letter queries all filter on
state, served by partial indexes that exclude them. So the window costs only storage, and a succeeded row keeps its
payload until it expires. A queue that carries large inline payloads should shorten it. Changing the window is one
`ALTER TABLE ... SET (ttl_expiration_expression = ...)` and does not rewrite the table.

## Claim safety for subject-keyed work

Handlers must be idempotent — the same payload can be delivered more than once after a claim expiry or reclaim.
But re-run safety alone does **not** keep an external system (for example a search index) on the latest version:
two handlers for the same subject can run concurrently and write **out of order**, leaving the index on an older
document. And once a payload can carry an inline snapshot of the subject's state (rather than a reference re-read at
handle time), duplicates for a subject are no longer interchangeable. So idempotence is necessary but not
sufficient — which is why subject-keyed queues opt into the two behaviors below with
`PostTransactionWorkQueueConfig.subjectIsUnitOfWork`. Enable it only when a queue's same-subject records are
interchangeable — the handler is idempotent and the newest re-derives everything older rows would have (e.g. a FULL
search reindex that reads current state). A queue whose records carry distinct, non-subsuming work must leave it off.

### Coalescing (newest wins, delete the rest)

Because rows are append-only with a random `work_id`, a hot `subject` (for example a product taking a burst of
updates) accumulates many active rows in one claim bucket. Each poll runs `store.deleteRedundantWork` inside the
lease transaction, before `claimDue`: for every subject with several active (`pending`/`retry_wait`) rows in the
bucket, the newest survives (by `created_at`, `work_id` tie-break) and the rest are deleted atomically, so they are
never dispatched. Losers are deleted rather than parked in a terminal state, keeping the table to only unfinished
work (plus dead-letters); the worker logs the deleted count per bucket and `faire.post_transaction_work.coalesced`
counts the deleted rows per queue.

The survivor must be the newest by `created_at`: for a queue that carries inline snapshots an older row is stale
content, so newest-wins is a correctness rule, not just a tie-break preference. `created_at` is millisecond
precision so that ordering stays unambiguous for sub-second same-subject updates.

### Per-subject claim serialization (at most one in-flight claim per subject)

Coalescing removes redundant _pending_ duplicates, but a `claimed` row already in flight is invisible to it, so a
newly-arrived record for that subject could still be claimed and processed concurrently. To prevent that, `claimDue`
skips a row whose subject already has a live (`claimed`, unexpired) row. The lookup is served by the existing
`state = 'claimed'` partial index (`idx_queue_name__claim_bucket__claim_expires_at`) with `subject` as a residual
filter, which stays cheap because the guard keeps at most one in-flight claim per subject (so in-flight `claimed`
rows per bucket track worker concurrency, not backlog). At most one claim per subject is in flight at a time, which
orders same-subject writes and closes the common lease-rebalance / claim-expiry window. Rows with no subject are
independent and never gated.

This narrows, but does not fully eliminate, concurrent same-subject processing: reclaim is a separate path, so a
handler that outlives its `claimTimeout` can still be re-dispatched while the original run is alive. Keep
`claimTimeout` comfortably above handler p99 to keep that rare. The airtight fix — version-guarded index writes so
an out-of-order write cannot regress the index — is deferred to the inline-payload adopter.

## Origins

Every publish names a `PostTransactionWorkOrigin`: why the work was published, such as `product_create` or
`product_update`. Adopters implement it with an enum so the labels stay a small fixed set. The label is stored in the
row's `origin` column and tags the per-item metrics, so latency and outcomes can be split by what caused the work.

- Rows written before origins were recorded have no origin and report as `unknown`.
- Coalescing keeps the newest row, so the surviving row's origin is the one counted at completion. Completions by
  origin therefore don't add up to publishes by origin for subject-keyed queues.
- A dead-letter revived by the re-enqueue backfill keeps its origin.

## Operating it

Every metric is tagged with `queue_name`. `published`, `pickup_latency`, `processing_latency`, `end_to_end_latency`,
`claim_outcome`, and `dead_letter` are also tagged with `origin` (see [Origins](#origins)), and `claim_outcome` and
`pickup_latency` additionally carry `claimant` (`owner` or `scavenger`); the queue-level gauges, poll metrics,
`reclaim`, and `coalesced` are not. Start with the question you need answered.

**Is work arriving, and how much of it succeeds?** `faire.post_transaction_work.published` counts work whose publishing
transaction committed. It is the denominator for rates: `claim_outcome` with `outcome:succeeded` or
`outcome:dead_lettered`, divided by `published`, gives the share of work that succeeded or was dead-lettered. For
subject-keyed queues, add `coalesced` to the numerator, since those rows were published and then replaced by newer
work. A row can be claimed several times, so don't divide `retry_scheduled` by `published`.

**Is the queue keeping up?** Check `faire.post_transaction_work.oldest_due_age`: how long the longest-waiting due row
has been waiting. It keeps rising whenever due work is not being claimed, whatever the cause, so it is the first thing
to alert on. `faire.post_transaction_work.backlog` shows where the unfinished work sits, by `state`:

- `due`: waiting for a worker. Growing means workers are not keeping up.
- `retry_backoff`: failed and waiting to retry. Look at handler failures.
- `in_flight`: a handler is running it.
- `claim_expired`: abandoned by a worker that died or overran. Reclaim should drain it within a poll cycle.
- `dead_lettered`: out of retries. Fix the cause, then heal with the dead-letter re-enqueue backfill.

Both gauges come from one pod at a time (`PostTransactionWorkBacklogSampler`, every 30 s), so read them with `max` by
`queue_name`. If they stop reporting, the sampler itself is not running.

**How fresh are the results?** `faire.post_transaction_work.end_to_end_latency` measures from publish to a successful
handler run, retries and backoff included: how stale the adopter's result (e.g. the search index) was. A dead-letter
revived by the backfill keeps its publish time, so its latency includes the time it spent dead-lettered.
`faire.post_transaction_work.pickup_latency` is just the wait from due to claimed.

**Are the workers alive, and does every bucket have one?** Every pod reports once per poll cycle:

- `faire.post_transaction_work.poll`: one count per bucket poll, by `result`. No polls means no worker is running the
  queue; `failed` polls mean the lease transaction is failing (usually the database; see the "Failed to lease work"
  warning for the cause).
- `faire.post_transaction_work.claim_leases` and `owned_leases`: the lease count the queue's buckets are split across,
  and how many of those leases each pod last reported owning. During handoffs those samples can overlap or go missing;
  the sum is a useful trend, not a count of locks currently held.
- `faire.post_transaction_work.claim_outcome` by `claimant`: split the claim rate (`count` by `claimant`) to see who
  is covering the work (see [the scavenger](#parallelism-and-coverage-claim-leases-and-the-scavenger)). It counts every
  claim, reclaims included, so it is the complete owner-vs-scavenger tally. An `owner`-only split means the lease owners
  cover every bucket; a sustained `scavenger` share means the worker fleet is scaled below the lease count and the
  backstop is carrying the buckets no lease currently holds, keeping `oldest_due_age` bounded while it does.
  `pickup_latency` by `claimant` is the matching latency split for the newly-due rows; the `scavenger` side runs at the
  sweep cadence, so its pickup latency is higher by design.
- `faire.post_transaction_work.poll_cycle_duration`: how long a pod takes to lease and process all its buckets.
  Cycles far longer than the poll interval mean the pod is saturated; raise the queue's claim leases.

**Where did a rollout stall?** Overlay deploy and pod events with these queue metrics:

- `faire.post_transaction_work.owner_shutdown_duration`: time spent joining this queue's poller, closing its worker,
  and releasing its lease pool. It excludes time spent shutting down earlier queues. `poller_stopped` reports whether
  the poller had stopped when the join returned; it does not confirm that Redis released a lock.
- `faire.post_transaction_work.owner_lease_first_poll_delay`: from observing acquisition to the first successful
  bucket poll for that lease, even when the bucket is empty. First poll does not imply every bucket was visited.
  `Acquired durable-work lease`, `Lost durable-work lease`, and `Released durable-work lease` logs carry the same
  `domain` and one-based `leaseIndex`. Only the release log confirms an unlock; a crash or expired key may not emit
  one.
- `faire.post_transaction_work.scavenger_sweep_duration`: time spent on one queue's sweep attempt, including polling
  and handler work. It excludes time before the sweep starts. Missing samples don't prove the queue was empty.

**What happens to each claim?** `faire.post_transaction_work.claim_outcome` counts every claim once, by `outcome` and
`claimant`:

- `succeeded`, `retry_scheduled`, `dead_lettered`: the handler result the worker recorded.
- `claim_lost`: another worker reclaimed the row first, so this result was discarded. Expected during crash recovery;
  a sustained rate means handlers outlive the claim timeout.
- `write_failed`: recording the result failed, so the row is re-run after its claim expires.

`faire.post_transaction_work.processing_latency` times each handler call, tagged `success`.
`faire.post_transaction_work.dead_letter` splits dead-letters by `reason` (`decode_failure`, `max_attempts`), and
`faire.post_transaction_work.reclaim` counts reclaimed rows and rows force-dead-lettered for never recording a result.

**Why are handlers failing?** Each handler failure and each undecodable payload is logged at warn with its stack trace,
queue, bucket, work id, subject, and attempt ("Durable work handler failed; ..."). The row keeps only the last error's
message and type in `last_error`.

**Did the work for a subject run?** Every log about one item carries its queue, bucket, work id, subject, and origin
under `custom_log_details.` keys, so `@custom_log_details.subject:<subject>` finds them all, and each success is
logged at info as "Completed durable work". To check whether a write took effect:

1. Look the subject up in `post_transaction_work`. `pending`, `claimed`, or `retry_wait`: still in progress.
   `dead_lettered`: out of retries, and `last_error` says why. `succeeded`: done (kept about a day; see
   [Retention](#retention)).
2. With no row, search the logs for "Completed durable work" with that subject. Its `publishedAt` is when the row was
   written. For a queue whose newest record re-derives everything (the search reindex), a completion published at or
   after the write means the write took effect, even when coalescing deleted the record the write itself published.
   With no completion, look for the subject's failure warnings.
3. Nothing in either place means no work was published for that write. Check the adopter's routing; for search, the
   indexing setting and whether the write's source refreshes the index synchronously in-request instead.

## SQLDelight notes

The store uses SQLDelight rather than Hibernate so claim predicates, ordering, `RETURNING` shapes, and JSONB
serialization stay explicit. Each store method creates a lightweight `CatalogsDatabase` from the provided
`Connection` via a thin `JdbcDriver` wrapper. This is intentionally per-call rather than singleton: the store
does not hold connection state between calls, and the `CatalogsDatabase` instantiation cost is negligible
compared to the SQL round-trip.

SQLDelight currently does not parse Cockroach `FORCE_INDEX` hints, so the queries keep the partial-index
predicates visible and leave explicit hints for a separately validated follow-up if the planner needs them.
