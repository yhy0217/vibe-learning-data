# Check catalog

Placeholders in `{braces}` come from the service file or are derived at run time (see
[services.md](services.md)): `{metric_scope}`, `{log_scope}`, `{services}`, `{web_services}`,
`{worker_services}`, `{code}`, `{db_apm_service}`, and `{cockroachdb.cluster}`. Run each query for the
current window and the previous window. Metric scalar queries take epoch milliseconds
(`Date.parse(dd.time.daysAgo(7))`). Thresholds are starting points: a candidate still has to pass
[triage.md](triage.md) before it becomes a ticket.

Common checks (A1–A3, C, E, F, K) run for every service. Datastore checks (A4, B, D, H–J) run only for
the datastore types listed in the service file.

Run every log query with `storageTier: "flex"` for both windows, including one-off counts made while
investigating or writing a ticket. The main index keeps 7 days, so it undercounts the oldest day of
the current window and returns nothing for the previous one.

- A previous-window count of 0, or a jump of more than 10x, next to a material current count is a
  storage artifact until a flex query for the same window confirms it. Re-run it on flex before
  writing it down.
- Never write "new this week" or "started this week" from a log count alone. Confirm the start date
  with a flex query over a longer window (up to flex retention), and name the date.

Every Datadog link in a ticket or report uses Faire's site, `https://faire.datadoghq.com/`, with the
query and the window in the URL (for logs `?query=...&from_ts=<ms>&to_ts=<ms>&storage=flex_tier`).

## A. Caches

Cache metrics inherit `faire.pod` / `faire.product_area` from the cache's declared `productArea`, so the
owner usually comes with the data.

### A1 `a1-low-hit-rate`

- Query: `sum:faire.cache.read.outcome{{metric_scope}} by {cache_name,cache_type,tier,result}.as_count()`
- Compute the **effective hit rate** per `cache_name`: requests = reads at the first tier present
  (`in_memory`, else `redis`); hits = `in_memory` hits + `redis` hits. Do not use a single tier's rate:
  a tiered cache with a low L1 rate and a high Redis rate is healthy.
- Known artifact: caches built with `getRedisLoadingCache`/`getRedisLoadingHashingCache`
  (`actionscopedcache` over `redisonlycache`) count every `in_memory` miss twice
  (`RealRedisOnlyCacheProvider` double wrap). When `in_memory` misses ≈ 2x `redis` reads, use
  requests = `in_memory` hits + `redis` reads.
- Threshold: effective hit rate < 10% on at least 4 of 7 days. Materiality: ≥ 30M misses/week (about
  50/s) and > 1M reads/week excluding the top day, so a spike cannot qualify on its own. A dataset with no
  found keys (below) is a finding at any volume.
- Cause split: `sum:faire.dynamo_backed_data_provider.get.results{{metric_scope}} by {cache,hit}.as_count()`
  and the same for `faire.redis_backed_data_provider.get.results`. `hit:true` = 0 means the dataset is
  empty or not loaded (a correctness finding); a low found share means absent keys; a high found share
  with a low cache hit rate means low key reuse. For DynamoDB-backed caches, also read
  `aws.dynamodb.item_count` for the table.
- Owner: dominant `faire.pod` from
  `sum:faire.cache.read.outcome{...} by {cache_name,faire.pod,faire.product_area}`; confirm against the
  `productArea =` at the cache declaration.
- Known root causes to check in code:
  - `RedisBackedDataProvider` (and its subclass `RegionalRedisBackedDataProvider`) fills Redis from S3
    and uses a no-op batch loader (`::loadNothing`), so **absent keys are never cached** and nothing
    reloads on a miss. A sparse dataset misses at both tiers on every request; each miss costs a Redis
    lookup.
  - `DynamoBackedDataProvider` has a real loader (`::loadFromDynamo`) that drops keys with no row, so
    absent keys are not cached either, but each miss costs a DynamoDB `BatchGetItem`.
  - `cache_type:actionscopedcache` at 0% means the key is never reused within a request; the cache adds
    overhead without benefit.
  - A key that embeds a per-request value (timestamp, session, full filter set).
  - A provider missing from the service's `bindSet<RedisBackedDataProvider>` is never loaded (log
    `"wasn't bound as a RedisBackedDataProvider"`).
  - A data pipeline wiped the backing table (`aws.dynamodb.item_count` 0).
  - Read-only consumer: the service reads the cache only through a method that does not fill it
    (`getCachedValuesOrNull` and similar) and has no writer. Signature: 0 hits every day. Confirm with
    the same `cache_name` by `service` without the service filter (another service with hits proves the
    cache works when filled) and a grep of `{code}` for the cache's filling methods.
- Callers: cache reads have spans named after the cache (`resource_name:<cacheName>_*`, with
  `@cache.key_count`). Sample them and walk `parentId` (`trace_id:<t> span_id:<p>`, one lookup at a time;
  parallel lookups return HTTP 429) to name the calling producers.

### A2 `a2-eviction-volume`

- Query: `sum:faire.caffeine.evictions{{metric_scope}} by {cache_name}.as_count()`, divided by the window
  seconds for evictions/s.
- Threshold: > 1,000 evictions/s fleet-wide.
- Why it matters: every eviction is a discarded object plus a reload; at thousands per second this is a
  direct allocation and GC source. Cite the E5 GC numbers in the ticket. Caffeine counts expirations as
  evictions, so say whether size or TTL drives it: compare
  `avg:faire.caffeine.estimated_size{{metric_scope}} by {cache_name,service}` with the cache's
  `maximumSize`; an average above 90% of the cap means size-driven evictions.
- Compare the configured `maximumSize` with the key space. Library defaults are sized for small key
  sets, so a cache keyed by a large entity population churns constantly at the default.

### A3 `a3-cache-errors`

- Query: A1 query, `result:(error OR timeout OR replica_error)` share of reads, plus
  `commoncacheloader.redis.*.deadlines_exceeded`.
- Decode failures: `sum:faire.standard_cache.frame_decode{{metric_scope},outcome:(deserialization_failed OR decompression_failed OR unsupported_serializer)} by {cache}.as_count()`.
  Tolerant decoding turns these into silent misses with no error log.
- Threshold: errors > 0.5% of reads, with > 1M reads/week; or decode failures > 0.1% of the cache's Redis
  reads.

### A4 `a4-wire-cache` (datastore type `wire_cache`)

- Queries: `faire.wire_cache.hits{{metric_scope}} by {cache,cache.level,result}`,
  `faire.wire_cache.read_errors`, `faire.wire_cache.version_conflicts`, and
  `faire.wire_cache.writes{{metric_scope}} by {cache}` against the entity's change volume
  `sum:faire.wire_cache.refresh.deduplication{{metric_scope},state:unique} by {entity_table}.as_count()`
  (map `entity_table` to `cache`).
- Threshold: Redis-level miss rate > 2% on at least 4 of 7 days (compute it per day; a two-day surge can
  lift the weekly rate alone), any read errors > 0.1% of reads, version conflicts > 2x week over week, or
  writes (minus Redis misses, which each write back) > 10x the entity's changes.

## B. CockroachDB (datastore type `cockroachdb`)

### B1 `b1-top-db-time`

- Query: `sum:trace.postgresql.query.duration{env:production,service:{db_apm_service}} by {resource_name}.rollup(sum)`
  (top 15) and the same for `.hits` with `.as_count()`. The duration metric is a gauge: without
  `.rollup(sum)` the scalar sum averages each bucket and undercounts frequent statements about 100x.
  Report each statement's share of the service's total DB time (the same query without `by`).
- Flag: a statement in the top 5 by total time that is not request-serving (tasks, admin, stats), or any
  top-15 statement whose total time grew > 2x week over week.
- Statements that fail rather than cost time are B7, not B1.
- Before the 2x growth test, merge statements whose `resource_name` differs only in the select list or
  hash suffix (same alias, table, and WHERE clause): adding a column to an entity changes both, so the
  statement looks new. Otherwise require it in the previous window's full list (limit ≥ 2,000).
- Find the code: grep the SQL fragment (table name plus a distinctive column or keyword) in
  `*Queries.kt` under `{code}` and `core/core-persistence/**`.
- To reach High confidence: (1) pull weekly hits and errors for the statement over 120 days to find the
  week it started or regressed, and match it with `gh api "repos/faire/backend/commits?path=<Queries file>"`;
  (2) split by `region` and read `db.pool.name` on one span (`HikariPool-rw` is a primary read); (3) look
  for a sibling query in the service that does the same check more cheaply and compare per-run cost.
- `trace.postgresql.query.*` carries no `faire.pod`, so B ownership uses rule 2 on the caller.
  CockroachDB plans are not in Datadog DBM; `EXPLAIN` evidence needs a human with cluster access.

### B2 `b2-n-plus-one`

- Primary source: Datadog APM recommendations, which detect N+1 patterns in traces and name the calling
  code: `apm_search_recommendations(services: {services}, env: "production",
insight_types: ["apm_insight"], subtypes: ["n_plus_one_db_query", "n_plus_one_api"],
issue_states: ["open"], start: "now-7d", timerange_filter: "occurrence")`. Each result gives the
  calling `resource`, the repeated `downstream_resource`, the run length, and an example trace.
- Group recommendations by calling `resource` (one ticket per calling method, listing its repeated
  statements). File when B6 sizing of the repeated statement meets B6's materiality gate and the run
  length is ≥ 5 for a resource in `{web_services}`, or ≥ 20 for a worker resource. Recurrence on 3 or
  more days is supporting evidence only: the API returns first and last seen, not occurrence days.
  Duplicate calls spread across producers in one request are invisible to the recommender; B6 finds
  them.
- Secondary source: B1 statements whose `resource_name` is a Hibernate collection fetch
  (`select_<alias>0_.<parent>_token_...`) and that run > 50M times/week, for patterns spread across
  many traces that the recommender does not flag.
- These usually mean a lazy collection or a lookup inside a loop; recommend batch fetching or a
  projection.

### B3 `b3-full-scan`

- Source: logs from the existing `CockroachDbFullTableScanReporterTask` (core persistence), which reads
  `crdb_internal.statement_statistics` hourly and logs each full-scan fingerprint:
  `service:{worker_services} env:production "Full Scan COCKROACHDB Query"`,
  aggregate by `@query` (count = number of hourly reports that saw it). Ignore `schema_version`,
  `crdb_internal`, and `SHOW` statements.
- Small-table exclusion: CockroachDB's cost-based optimizer picks a full scan when it is the cheapest
  plan, which is normal for small tables or unselective predicates. Do not file a full scan on a table
  with fewer than 10,000 rows. Get row counts from `max:faire.db.size.rows{env:production,service:{worker_services},table_name:<table>}`.
  If the service has no production value, check `CockroachDbFetchTableSizeTask` errors first (row
  counts are written only after its size step succeeds); for replicated tables in a monolith-extracted
  service, use the source table's owner (`service:backend-worker`). A full scan on a larger table means
  no usable index for the predicate and is a finding.
- Coverage gap: the task runs only on the worker leader and filters `app_name` to its own `DD_SERVICE`,
  so it reports worker statements only. State this in the report until the reporter covers every app
  name of the service.
- Threshold: seen in > 24 hourly reports in the window.
- Cluster trend: `sum:crdb_dedicated.sql.full.scan.count{cluster:{cockroachdb.cluster}}.as_count()`;
  mention it in the ticket, do not file on it alone.
- The reporter logs presence only, not execution count or rows read (`statistics->'statistics'->'rowsRead'`
  and `count` are not logged; report this gap). Size the statement from B1 (mean latency = duration /
  hits, with `.rollup(sum)`); otherwise say it is unsized. Mean latency is a hint, not proof: a fast
  "full scan" may be a limit-bounded scan that stops early, and a slow statement missing from the
  reporter is not proven efficient (a lookup join reading most of a large index is not flagged). Confirm
  with rows read before setting confidence.
- Find the code: grep the table and filter columns, then check the table's indexes in the service's
  migrations.

### B4 `b4-contention`

- Queries: `crdb_dedicated.txn.restarts`, `crdb_dedicated.sql.distsql.contended.queries.count` on
  `cluster:{cockroachdb.cluster}`, and F1 lock-exception issues
  (`PessimisticLockException`, `LockAcquisitionException`, `OptimisticLockException`).
- Threshold: cluster metrics > 2x week over week, or a lock-exception Error Tracking issue > 10K
  events/week. Attribute contention through F1's stack traces, not the cluster metric.
- Measure lost work, not attempts: issue counts include every retry attempt of
  `RealTransactionManager.runWithRetries`. Query `{log_scope} "Transaction failed after maximum"` by
  `@error.kind`; only these exhausted retries reach the consumer or job.
- Before filing, check whether the code catches the lock exception and retries (for example
  `JobRun.tryLater` on `isRowLockNotAvailable()`). A handled `NOWAIT` conflict loses no work. File it
  only when the retries add material latency or job load, and say in the ticket that the exception is
  handled.

### B5 `b5-unbounded-query`

- Source: `@logger.name:"com.faire.persistence.TypedCriteria"` ("Unbounded query returned N rows"),
  aggregate by `@callingMethod`; the stack trace in `@error.stack` gives the caller chain.
- Threshold: > 100K events/week per `callingMethod`.
- A method that already chunks its input (`chunked(n)` with `n` > 1000) is a logging false positive
  (the warning fires per chunk): do not file it; list it under "observed, not filed". Read its stack
  first: when the chunked input comes from an unbounded upstream query that is itself over threshold,
  add the chunked counts to that finding's evidence.

### B6 `b6-repeated-statements`

Statements that run tens of millions of times a week, each cheap, from code that could cache, batch,
de-duplicate, or drop the call. B1, B2, and B5 miss them: the trend is flat and no single trace repeats
them 20 times. These are often the largest share of the service's DB time.

1. **Rank** (both windows): executions
   `sum:trace.postgresql.query.hits{env:production,service:{db_apm_service}} by {resource_name,base_service}.as_count()`
   and DB time with the B1 duration query `by {resource_name,base_service}.rollup(sum)`. Candidates: the
   union of the top 20 by executions and the top 20 by DB time. Report executions/s, mean ms, share of
   total DB time, and the web/worker split (`base_service`). The bare `postgresql.query` resource (one
   non-prepared statement per transaction) is sized but not attributed.
2. **Map metric to spans.** The metric `resource_name` ends with the first 5 hex characters of the span
   `resource_hash` (`..._49233` is `492330704a6798`); short statements have no suffix, so match the SQL
   prefix. `aggregateSpans` on `env:production service:{db_apm_service}` by `resource_hash`
   (limit 400) with `resource_name` gives the map.
3. **Find the caller from traces.** No metric carries the parent. For each hash, take 2 trace IDs from
   each of two daytime slices on different days, fetch each with `v2.APMTraceApi.getTraceByID`, and walk
   up from the DB span: the nearest `transaction.run` / `trace.annotation` span is the code frame, the
   outermost entry span (`servlet.request`, `http.action`, `job.run`, `event.consume`) is the endpoint or
   job, and the count of the statement per entry span is executions per request. One hash per
   `execute_code` call (60 s limit; parallel trace fetches run out of memory). `apm_query_trace` answers
   per-transaction questions.
4. **Measure repetition at scale** with indexed-span ratios (same retention, same traces):
   `aggregateSpans` on `env:production service:{web_services} operation_name:(transaction.run OR trace.annotation)`
   by `resource_name` for the loaders from step 3, divided by the count of the producer's `[0]` span
   that calls them. Above 1.2 calls per graph run is duplication in one request. `[1]`, `[2]` producer
   spans are `@Batched` batches; batches with different inputs are batching, not duplication.
5. **Classify** in code: (a) duplicate calls in one request, fixed with an action-scoped memo
   (`ActionScopedCacheProvider.getLoadingCache`); (b) slow-changing brand- or product-keyed data loaded on
   every request with no cache, fixed with a keyed cache plus invalidation or a TTL; (c) a path that
   bypasses an existing cache; (d) a parent lookup or lock repeated per child in one transaction (its cost
   is usually lock wait: send to B4). Retailer-specific data loaded once per request, or misses on an
   existing cache (send to A1), are expected: observed, not filed.
6. **Size the fix:** removable executions = executions x removable share (a: 1 − 1/calls per run; b: an
   estimated hit rate, stated as an estimate; c: the bypass share); removable DB time = that x mean ms.
   Check per-execution latency in a sample trace before claiming DB time.
7. **Materiality:** request path: removable ≥ 10M executions/week (about 16/s) or ≥ 50K DB-s/week.
   Worker: removable ≥ 100K DB-s/week. Medium when the statement family is ≥ 5% of the service's DB
   time; Low below that unless the latency is user-visible.

Entity: the calling `class.method` (one ticket per calling method, listing its statements). A statement
whose caller is already a B2 or B5 finding is evidence for that ticket, not a new one.

### B7 `b7-statement-errors`

Statements that fail inside work that no monitor sees fail: a cache load or fallback that swallows the
error, or a scheduled task whose result nobody reads. Endpoint and job error monitors fire on the
outcome, not on the statement.

- Query: `sum:trace.postgresql.query.errors{env:production,service:{db_apm_service}} by {resource_name,base_service}.as_count()`
  next to the B6 `.hits` query, both windows.
- Threshold: errors > 5% of the statement's executions with ≥ 20 errors/week, or a periodic task or
  cache load whose statement fails on most of its runs (the work never completes).
- Read the error (`@error.message` on a sample of error spans): a statement timeout or a cancelled query
  is a B7 finding; lock and retry errors go to B4; constraint violations and other code defects go to F1.
- Say what the failure costs: the data that stays stale or missing, the fallback served, the retries,
  and the DB time spent on work that is thrown away.
- Entity: the calling `class.method`, or the task name.

## C. Datadog cost

### C1 `c1-log-volume`

- Query: logs aggregate on `{log_scope} status:info` by `@logger.name` (sort with
  `{type:"measure", aggregation:"count", order:"desc"}`, limit 80). Totals:
  `datadog.estimated_usage.logs.ingested_bytes` by `service` for `{services}`.
- Candidates: every info logger with ≥ 1M events/week, or whose last 3 full days scaled to a week reach
  1M (a ramp). Loggers > 20M events/week are always reviewed, Medium by default.
- For each candidate: sample 30 events over 3 days, group the messages and count each with a full-text
  query (for shared library loggers, also by `service`, `@faire.product_area`, and the caller, setting,
  or job attribute); estimate GB/week as in C2; open the log site on `main`; check the daily series up
  to the run time, and if the dominant message already stopped, record it as observed with the last hour
  seen.
- Value test. File when the dominant message is: a per-request, per-item, or per-job success or
  outcome; step tracing or a payload dump; an expected empty result ("no X found"); the same small set
  of entities repeated (distinct entities < 10% of sampled events: keep the signal with `SlowLogger`
  keyed by the entity, or a metric); or configuration noise from one setting, job, or caller (> 80% of
  the logger: route it to that owner with the configuration fix). Do not file a documented temporary
  diagnostic with a removal condition, startup and lifecycle logs, or anything under about 2 GB/week.
- Priority: Low under 20M/week; one level up when > 2x week over week, unless the growth is a one-off
  backfill or a message that already stopped. Usually auto-fixable (level, `SlowLogger`, metric, or index
  exclusion).
- One ticket per logger. Bundle loggers only when they have the same owning team and the fix lands in
  the same package or config file; a bundle has one `Fingerprint:` line per logger and counts as one
  ticket toward the caps. When a ticket filed in the same run already edits that file (for example a
  log index exclusion), add the logger there instead.
- Framework loggers that log once per request, per publish, or per job usually have an opt-out (an
  action annotation or a queue option). Look for it before proposing a code change.
- Check whether the main index already excludes it:
  `platform-configs/infra/terraform/sox/platform/datadog-log-indexes/` (read its `AGENTS.md` before
  suggesting a change there). An exclusion saves indexing only, not ingest; prefer a source-side fix when
  ingest dominates.

### C2 `c2-warn-error-volume`

- Query: the C1 aggregate with `status:(warn OR error)`, by `@logger.name`.
- Event size (stack traces make warn/error events large): sample at least 30 events per top logger across
  3 time slots, and scale their JSON size by the service's billed-to-JSON ratio
  (`datadog.estimated_usage.logs.ingested_bytes` / `ingested_events`, divided by the JSON size of a
  random sample of the service's events).
- Threshold: > 2M events/week, or > 20 GB/week estimated, from one logger. This is a pure cost check and
  applies whatever F1/F2 decide about the meaning of the events.
- One ticket per logger: when F1 or F2 also files the same logger (degraded behavior, defect), file one
  ticket under F and put the cost numbers in it; otherwise file a C2 cost ticket recommending a lower
  level, a metric, `SlowLogger`, sampling, or dropping the stack trace. `com.faire.persistence.TypedCriteria`
  cost goes in the B5 per-caller tickets, never a C2 ticket.
- One exception logged at several layers (transaction, consumer, retry executor) is one cost family:
  count the layers together and file the duplicate logging once, at the innermost layer that logs it.
- Threshold-style warnings ("smaller than expected", "is empty", "fewer than"): pull the daily series as
  far back as flex retention allows. A step change means a code change; list commits on the logger's file
  and on the inputs it counts and match the merge time to the step. A warning that fires on every
  request usually means a setting that does not fit the code path it is on; read the configuration
  that enables the warning, not only the log site.

### C3 `c3-apm-volume`

- Query: `sum:datadog.estimated_usage.apm.ingested_bytes.by_tag` by `service` for `{services}`.
- Threshold: > 30% growth week over week. Look for per-item producer spans (`[N].produces` resources
  from `@Batched(1)` nodes) and the E7 `@Trace` pattern.

### C4 `c4-metric-cardinality`

- Find the service's custom metrics with free-string labels by grepping `stringLabel` in `{code}`.
- Volume: indexed points per metric from `listVolumesByMetricName` with `windowSeconds` 604800 and
  1209600 (previous week = 14-day minus 7-day).
- Tags: `get_metric_cardinality_profile(active_window: "1w")`.
- Threshold: indexed points > 2x week over week; or, for a metric with > 10M indexed points/week, no
  actively queried tags, or a tag with > 50 values that is never queried.

## D. DynamoDB (datastore type `dynamodb`)

Scope is the tables the service owns, taken from Terraform each run: every `aws_dynamodb_table` `name` in
the service's `terraform_project`, with the environment set to `production` (including each `for_each`
key). Build the filter as an explicit list: `tablename:(<name1> OR <name2> OR …)`.
Do not use name globs: table names come in several shapes (`production.<service>.<table>`,
`<service>.<table>.production`, and legacy `<table>.production`). Confirm each name appears in Datadog;
report any that do not.

### D1 `d1-throttling`

- Queries: `aws.dynamodb.throttled_requests by {tablename,region,operation}`,
  `aws.dynamodb.write_throttle_events`, `aws.dynamodb.read_throttle_events`, with
  `consumed_*_capacity_units` avg and max, `provisioned_*_capacity_units`,
  `successful_request_latency.samplecount` by operation, and the table's billing mode from Terraform.
- Threshold: > 10K throttles/week on any table, counting
  `max(throttled_requests, read_throttle_events + write_throttle_events)`; report both.
  `throttled_requests` counts a `BatchWriteItem` only when every item in it is throttled.
- Global tables: throttles only in a replica region are probably replication writes (shown as
  `putitem`). Check `replication_latency` and whether that region serves reads before judging impact.
- The existing monitor only fires near **max** capacity. Throttling well below max means bursts faster
  than autoscaling reacts, a hot partition, or (on-demand tables) traffic far above the previous peak;
  say which the data suggests. For on-demand tables, compare the window's peak with the 30-day
  `max:aws.dynamodb.consumed_*_capacity_units`: throttling below half the previous peak points to hot
  keys. Note whether Contributor Insights is enabled (`aws_dynamodb_contributor_insights` in Terraform).
- Writers outside the backend: `gh api -X GET search/code -f q='<table name> org:Faire'` (data pipelines
  often bulk-load tables with batch writers that retry unprocessed items). Confirm each load completes
  from the daily `successful_request_latency.samplecount` of the write operation. File only when reads
  are throttled, a load fails or is missing, or throttling grows toward a user path. Owner of an external
  writer: rule 2 on the DAG's directory and `team:` tag.

### D2 `d2-over-provisioned`

- Threshold: provisioned tables with avg consumed / provisioned < 20% for the whole window.

## E. JVM, threads, executors

Primary source: `get_profiling_service_insights(queryString: "service:({services}) env:production", fromString: "now-7d")`.
Then use `explore_profiling_flame_graph` with the matching profile type to find the code frame. Flame and
call graphs aggregate a sample of 100 profiles: use them to find frames, but take shares from
`get_profiling_timeseries` with `@stack.*` filters over the same window, and report both when they
disagree.

### E1 `e1-lock-contention`

JVM lock waits (`synchronized`, `ReentrantLock`, `ConcurrentHashMap.compute`). Database row locks are B4;
virtual-thread pinning on `synchronized` is E2.

- Source: insight `contention`, then `explore_profiling_flame_graph(profileType: "lock-acquire-time")`
  and `lock-acquire-samples` per service over the window. Flame graph values are averages per profile
  (per pod) per minute, so compare them with the same service's `cpu-time` total from the same call
  shape, never with fleet totals.
- Threshold: lock wait > 2% of the service's CPU time, or one call path > 1 s/min per pod. On
  `{web_services}`, also file a call path that waits on request threads for > 0.5 s/min per pod, because
  that wait is added directly to request latency.
- Find the first `com.faire` frame above the JDK or library lock frame before filing. Known patterns:
  - **Cache load under lock:** `LocalLoadingCache.get` → `ConcurrentHashMap.compute`. Caffeine runs the
    loader while holding the map bin lock, so every thread asking for a hot key waits while one thread
    calls Redis or the database. The fix is `refreshAfterWrite` or an async cache, so readers are served
    the old value while one refresh runs. A single global key (feature lists, trees, settings) makes this
    worse.
  - **`synchronized` around I/O:** a lock held while doing network or database calls. Narrow the
    critical section to the in-memory update.
  - **Shared mutable singleton:** a lock on a per-request path that only protects lazy initialization.
    Initialize eagerly or use `lazy(PUBLICATION)`.
- Ownership: the code that holds the lock (rule 2), or the cache library owner when the pattern is in
  the shared cache code itself (rule 3).

### E2 `e2-virtual-thread-pinning`

- Insight `VirtualThreadPinned`; materiality: > 60 s pinned per week.

### E3 `e3-thread-pools`

- Insight `ThreadPoolSizeRule` and `max:jvm.thread_count{{metric_scope}} by {service}`.
- Threshold: thread count > 1,500, or > 20% growth week over week. The Jetty pool size alone is
  report-only.

### E4 `e4-executor-rejections`

- Query: `sum:faire.executors.rejected_work_execution{{metric_scope}} by {name,service}.as_count()`.
- Threshold: > 100K/week **and** > 0.5% of executions
  (`count:faire.executors.execution_ms{{metric_scope}} by {name,service}.as_count()`), or
  `faire.executors.wait_before_execution_ms` p99 > 10 ms.
- Read the executor's `workRejectionPolicy`: with `CALLER_RUNS` the work is not lost but runs on the
  submitting (often Jetty request) thread, which removes parallelism and adds latency. Rejections on
  `{web_services}` matter more than on worker services.
- Exclude executors named `kafka-*`. They are per-partition Kafka consumer pools (`RealKafkaExecutor`:
  1 thread, queue of 5, `ABORT`); a rejected batch is queued and retried, so rejections are
  backpressure, not lost work, and consumer delay is already monitored.

### E5 `e5-gc-pressure`

- Insights `FullGc`, `LongGcPause`, `GcPauseTargetRule`, `JavaGcOverhead`, and
  `max:jvm.gc.live.data.size` vs `max:jvm.gc.max.data.size` by `service`. For Full GC time use
  `jvm.gc.major_collection_time`; `jvm.gc.major_collection_count` `.as_count()` returns fractions and
  cannot count Full GCs.
- Threshold: any G1 Full GC, any pause > 1 s, GC overhead > 4 cores, or live data after GC > 85% of max.

### E6 `e6-allocation-hotspots`

- Insight `AggregationPrimitiveToObjectConversion` and the `alloc-size` flame graph, filtered to frames in
  `{code}` and `core/`.
- Materiality: > 1% of total allocation. Startup-only frames (reflection scans, module setup) are not
  findings.

### E7 `e7-cpu-hotspots`

- Source: `explore_profiling_flame_graph(profileType: "cpu-time", queryString: "service:{web_services} env:production")`
  over the window; rank `com.faire` frames by self and total time.
- Threshold: one frame (or its call path) > 2% of the service's CPU doing avoidable work: repeated
  serialization or parsing, regex compilation, reflection, logging string building, sorting or copying
  large collections in a request loop, or recomputing something cacheable.
- Tracer overhead: `@Trace` on a recursive or per-item method. Count `aggregateSpans`
  by `resource_name` for the service; one resource above 25% of its indexed spans is a candidate.
- These are often auto-fixable (a local change in one method); check against auto-fix.md.

### E8 `e8-exceptions-as-control-flow`

- Source: the `exception-samples` profile type, grouped by `exceptionClass` and throwing frame.
- Threshold: an exception type thrown > 100/s fleet-wide that is caught and discarded (not logged as an
  error), for example lookups that throw `NotFoundException` on a normal miss, or parsing that throws on
  expected input; and either the throwing path costs > 0.5% of CPU or the exception marks a failure
  (decode, parse, timeout) rather than a lookup miss. Stack capture makes these expensive; recommend a
  nullable or result-returning API. A swallowed cache decode failure also shows in A3.

### E9 `e9-tight-timeouts`

- Source: F1 timeout issues (`RunnableNodeTimeoutException`, `ProducerGraphTimeoutException`,
  `RuntimeTimeoutException`, `TimeLimiter` "Time limit exceeded"). For each, find the configured timeout
  in code (node `@Timeout`/`timeout =`, `TimeLimiter` duration) and the p95/p99 of the guarded work
  (`aggregateSpans` `pc95`/`pc99` of `@duration` on the dependency span; producer node spans have no
  `trace.*` metrics, so take node p95/p99 from `faire.producer_runtime.produce`).
- Threshold: the timeout is below the guarded work's p95, or timeouts exceed 0.5% of executions with more
  than 100 events/week. A timeout that fires that often means a silently degraded response (missing
  section or fallback) rather than protection against outliers.
- Count timeouts and executions from the same full counter (the feature's outcome or timeout metric, or
  error logs). Never divide Error Tracking events by `count:faire.producer_runtime.produce`: they count
  different subsets and can overstate the rate several times.
- Not an E9 finding: `RunnableNodeTimeoutException` "after N ms" with N far below the node timeout and
  caused by "request deadline is already exceeded". The request budget was spent upstream.
- Do not just recommend raising it: say whether the work should get faster, be cached, or the budget
  should change, and what the request-level latency budget allows.

## F. Errors and warnings (judgment required)

Volume alone never decides an error or warning finding. Every candidate is read, its emitting code is
opened, and it is classified before triage.

### F1 `f1-error-issues`

- Source: Datadog Error Tracking, which groups error logs and spans into issues with counts, first seen
  version, and code location: `search_datadog_error_tracking_issues(query: "service:({services})
env:production", persona: "BACKEND", from: "now-7d", order_by: "TOTAL_COUNT",
includes: ["impact", "timing", "location"])`. Page through **all** issues, not only the first page.
- Sizing: `total_count` of an APM-sourced issue counts only ingested error spans and can be 3–12x below
  the true count. Size every issue from its error log or a feature counter before applying the gate
  below; for an issue with no error log, scale `total_count` by the ingested share of its error spans.
- Review set: every issue with ≥ 50 events in the window (sized as above), every issue first seen in the
  window, and every issue flagged as a regression. Skip `IGNORED` and `EXCLUDED` issues.
- Environment: the issue title comes from the first event ever seen, so a title naming another
  environment's resource does not make the issue non-production.
  Group its events by `env` and by the role or resource in the message
  (`analyze_datadog_error_tracking_errors`) and judge only the production events.
- Open the code at `file_path` / `function_name` (or the first frame under `{code}`) and classify:

  | Class                              | Examples                                                                                                                                                      | Default action                                                                                                                                                                                                          |
  | ---------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
  | Code defect                        | `NullPointerException`, `IllegalStateException` from our code, `NonUniqueResultException`, wrong-key lookups                                                  | File                                                                                                                                                                                                                    |
  | Replication ordering (expected)    | "Parent X not found for Y" from `getParentEntities` in replication consumers: the child event arrived before its parent and is retried until the parent lands | Do not file. Flag only if the same entity token keeps failing on 3 or more separate days, the event reaches a DLQ or exhausts retries, or the volume is > 2x week over week                                             |
  | Data integrity                     | Drift that does not heal: version older than job data, WireCache heal-job mismatches, missing rows after retries                                              | File; group by entity class and code location                                                                                                                                                                           |
  | Contention                         | Lock and optimistic-lock exceptions                                                                                                                           | File via B4 when over threshold                                                                                                                                                                                         |
  | Expected condition logged as error | `NotFoundException` / `ForbiddenException` for business rules, client cancellations                                                                           | File at Low priority: wrong log level hides real errors and costs ingest                                                                                                                                                |
  | Dependency or transient            | Timeouts, `429`, "Service is overloaded", gRPC `UNAVAILABLE`                                                                                                  | Observe; file only if > 2x week over week or the code has no retry or fallback                                                                                                                                          |
  | Configuration or permission        | IAM `AccessDenied`, S3 `403`, "not authorized to perform"                                                                                                     | File as reliability if it occurred in the 24 hours before the run (query up to the run time), whatever day it started. If it stopped earlier, record it as observed with the last-seen time and the fix that stopped it |

- **Permission and configuration failures.** Count them from error logs (`@error.message:*<resource>*`),
  not Error Tracking, which can undercount about 10x. Group by role or principal, resource, and route or
  caller to find what is affected, and read the caller's fallback to say what users see (a data provider
  that swallows load failures returns empty data, so the page renders without it). Read the
  platform-configs history of the role's IAM file (`gh api "repos/faire/platform-configs/commits?path=<file>"`)
  and compare a grant's merge time with the last event (the apply usually lands within about 10 minutes):
  errors that stopped after it are already fixed. Still occurring: file in the caller's team, High when
  users see missing content on every request; auto-fixable when the fix is one line in an existing IAM
  policy document.
- **Unaddressed errors.** An issue still `FOR_REVIEW`, with no linked Linear ticket, and ≥ 50
  events/week for 2 consecutive weeks is a candidate however old it is: being old is not a reason to
  ignore it.
- **Attribute to the change that introduced it.** For an issue first seen in the last 30 days,
  `first_seen_version` is the SHA of the first **deploy** that showed the error, which bundles several
  commits. List the commits that touched the failing code (the throwing frame and the first frame under
  `{code}` or `core/`) in the 48 hours before that deploy
  (`gh api "repos/faire/backend/commits?path=<file>&until=<deploy time>"`; the checkout is shallow, so
  do not rely on local `git log`). When one did, link its PR in the ticket and route per ownership rule 2
  on the changed code. When none did, say the cause is likely data or a dependency, not that deploy.
  A commit that renamed the throwing function or moved the throw changes the stack fingerprint, so an old
  failure opens a new issue: look for the predecessor issue before blaming that commit.
- Fingerprint entity: the Error Tracking `issue_id`, or for grouped issues the error type plus code
  location. Link the Error Tracking issue in the ticket.

### F2 `f2-warning-review`

- Source: warn logs aggregated on `{log_scope} status:warn` by `@logger.name`, then by `@error.place`
  (or `@error.kind`) and a sampled message template (`@callingMethod` is set only by `TypedCriteria`).
  Review the top 30 patterns by volume and every pattern that is new or more than 2x week over week.
- For each pattern, sample 2–3 events, open the log site, and classify:

  | Class              | Meaning                                                                                                     | Action                                                    |
  | ------------------ | ----------------------------------------------------------------------------------------------------------- | --------------------------------------------------------- |
  | Degraded behavior  | A fallback is served, data is missing or dropped, a contract or invariant is violated, a retry is exhausted | A reliability or performance finding, whatever the volume |
  | Expected condition | Optional data absent, a size cap hit, a known edge case                                                     | No F2 finding; C2 still covers its cost                   |
  | Misclassified      | Should be an error (real failure) or debug (routine detail)                                                 | File at Low priority when > 1M events/week                |

- A warning that carries a stack trace for an expected condition also counts toward C1 log cost.

### F3 `f3-config-warning-review`

Warnings that frameworks and libraries log while the service starts or binds its configuration. They
scale with deploys, not traffic, so they never reach F2's volume ranking, yet one can mean that something
the service declared is not in effect.

- Source: warn and error logs over `{log_scope}` (flex) from startup threads or framework packages
  (dependency injection, HTTP and RPC servers, auth, configuration binding), grouped by `@logger.name`
  and message template. Divide each template's count by the number of containers that logged it: a
  constant count per container means a per-start warning.
- No volume gate: review every per-start or per-binding template.
- Open the emitting code at the dependency version the service pins, and decide from the code, not the
  message, whether a declaration is ignored, overridden, widened, or replaced by a default (access
  annotations, timeouts, retries, pool or queue sizes, limits, configuration keys, bindings). Messages
  can misstate the effect.
- Classify: declared behavior not in effect is a reliability finding. Deprecations and cosmetic warnings
  are observed, not filed. Pure cost goes to C2.
- Access control: set the priority from reachability first. High when the endpoint is publicly routed or
  user-facing, whatever its current callers. Medium when it is reachable only inside the cluster. Low
  only when it is cluster-only and every caller found in traces and code is a shadow or comparison read
  whose response is not served.
- One ticket per declaration pattern in the same code; entity: the emitting logger class plus the
  declaring class or configuration key (`<logger>.<declaring class>`). Check for a security ticket on the
  same mechanism and relate it.

## K. Resources and autoscaling (cost)

Before filing K1 or K3, list the last 90 days of commits to the service's `env.production*.yaml`
(`gh api "repos/faire/platform-configs/commits?path=<file>"`) and read any that changed the same value.
A reviewed or reverted change is a decision to respect: do not file. A floor raised for temporary work
that has finished (for example a backfill) is a finding.

### K1 `k1-cpu-request`

- Queries: `avg:kubernetes.cpu.usage.total{{metric_scope}} by {service,kube_container_name}` (nanocores)
  and `avg:kubernetes.cpu.requests{...}` (cores), plus the p95 of usage over the window.
- Threshold: the main container's p95 CPU usage < 50% of its request all week. Ignore sidecars
  (`linkerd-*`). Use `avg:` per pod, never `sum:` across pods over a multi-hour rollup: deploys churn
  `pod_name`, and the sum overstates use several times.

### K2 `k2-memory-headroom`

- Queries: `avg:kubernetes.memory.usage`, `avg:kubernetes.memory.requests`, and
  `avg:kubernetes.memory.limits` by `service,kube_container_name`.
- Threshold, reliability (OOM-kill risk; correlate with E5): native memory (usage −
  `jvm.heap_memory_max`) > 90% of the non-heap budget (`k8s_*_jvm_nonheap_memory`), any
  `kubernetes.containers.last_state.terminated{reason:oomkilled}`, or usage growing week over week. For a
  JVM service, usage above 90% of the limit is normal: the heap is sized to limit minus the non-heap
  budget. Cost: p95 usage < 50% of the request.

### K3 `k3-autoscaler-pinned`

- Queries: `max:kubernetes_state.hpa.{current,min,max}_replicas{horizontalpodautoscaler:{service}*,kube_cluster_name:production} by {horizontalpodautoscaler,region}`.
  These metrics have no `service` tag.
- Threshold: replicas at the minimum for the whole window while K1 shows CPU well under target (lower
  the minimum or the request), or at the maximum for > 10% of the window (capacity risk). The Terraform
  values live in the service's `env.production*.yaml` (`k8s_*_min_replicas`, `k8s_*_max_replicas`,
  `k8s_*_target_utilization_percentage`).
- Worker services: the HPA scales on CPU only, so an IO-bound backlog (a Backfila task, an `EXTRA_LOW`
  queue) keeps pods at the floor with low CPU, and the extra floor is in use. Before proposing a lower
  floor, run `avg:faire.message.time_in_queue_ms{env:production,service:<worker>} by {region,queue}`
  daily up to the run time; do not file while any queue's daily average exceeds about 10 minutes and is
  rising. Read the PR that set the floor and check the condition it names.

## H. Redis (datastore type `redis`)

CPU, memory, and network are monitored by `faire_redis_cluster`; do not check them.

- `h1-redis-command-mix`: `sum:faire.redis.operation.calls{{metric_scope},cluster:{service}.redis.*} by {command}.as_count()`;
  flag `KEYS`, large `MGET` batches (`max:commoncacheloader.redis.mget.keysize{{metric_scope}} by {cache}`
  above 10,000), or a command whose rate grew > 2x week over week.
- `h2-redis-evictions`: `sum:aws.elasticache.evictions{replication_group:<group>} by {cacheclusterid}.as_count()`
  for each of the service's replication groups (or `cacheclusterid:<group>-*`); flag > 0 sustained.

## I. Elasticsearch (datastore type `elasticsearch`) — not implemented

Candidate signals when implemented: slow query share by index, search thread-pool rejections, and
shard imbalance. See the `analyze-elastic-query` skill.

## J. ScyllaDB (datastore type `scylladb`) — not implemented

Candidate signals when implemented: per-table read latency and timeouts, large partitions, and
tombstone warnings.
