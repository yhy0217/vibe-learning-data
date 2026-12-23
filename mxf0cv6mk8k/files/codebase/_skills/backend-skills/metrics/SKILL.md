---
name: metrics
description: >
  Create new Kotlin metrics using Faire's Metrics 2.0 framework (OpenTelemetry-based). Use this
  skill whenever someone wants to add observability, track counts, measure latency, monitor system
  state, or instrument code with a metric. Trigger for phrases like "add a metric", "create a
  metric", "track X with a metric", "instrument this with metrics", "emit a
  counter/gauge/distribution", "track latency", or "measure how often X happens".
paths:
  - "**"
metadata:
  id: bc21ce2b-98eb-475e-86e3-03122a95fb91
  version: 10
  product_area: OBSERVABILITY
---

# Creating a Metric at Faire

Faire uses **Metrics 2.0**, an OpenTelemetry-based framework where each synchronous metric is a
statically defined Kotlin `object`. This replaces the old `MetricsClient`/StatsD approach with
type-safe, label-validated, no-injection-required metrics. The one exception is **observable**
(callback-driven) metrics for state the code samples rather than pushes — see
[Observable metrics](#observable-callback-driven-metrics).

## Step 0: Do we actually need this metric?

**The cheapest metric is one we never record.** Metrics cost real money (Datadog charges per unique
label-value combination), so before writing any code, assess whether the request is worth a new
metric.

### Proceed immediately with a design proposal

When the request has an obvious operational purpose, **propose the metric in your first response**
(type, labels, skeleton code). Do not block on a discovery questionnaire first. Common clear cases:

- **Job or task outcomes** (success/failure, retry counts) → `LongCounterMetric` with a bounded
  `enumLabel` for result
- **External API or dependency latency** with a bounded caller dimension (e.g. brand vs retailer) →
  `LongDistributionMetric` with an `enumLabel` for caller type; measure with
  `.trackExecutionTime()`
- **Business events** with bounded enum/boolean labels (checkout result, payment method, etc.)
- **Sampled state the code does not push** (cache stats, pool depths, queue sizes), especially
  monotonic totals since process start → `ObservableLongCounter` / `ObservableLongGauge` fed by an
  `ObservableMetricSource`

You may add brief follow-up questions at the end, but the first response must already show the
intended metric shape.

### Ask before creating

If the operational purpose is uncertain, or an existing metric may already cover the need, search the
codebase for relevant metrics and ask:

1. Which specific question or operational need does this metric address that isn't covered today?
2. Is there a dashboard or alert you have in mind, or a concrete incident this would have helped with?
3. Here are existing metrics in the area — do any of these already cover your need?

Only wait for answers before writing code when the request is ambiguous or likely duplicates
platform instrumentation.

### When to push back (refuse to create a metric)

**Do not create a metric** in these scenarios — instead, explain why and suggest alternatives:

1. **Platform-level metrics already exist**: HTTP request/response metrics (status codes, latency,
   throughput) are already tracked by `FaireServletRequestHitMetric` (`faire.servlet.request.hit`)
   and similar platform infrastructure. Do not create duplicates.

2. **High-cardinality label requested**: If the user asks for a label that has unbounded or very
   high cardinality (e.g., user IDs, merchant IDs, order tokens, request IDs), **refuse to include
   it**. Explain that this would create millions of time series and cost a fortune. Suggest using
   structured logs with `Logger` for high-cardinality debugging data instead.

3. **No clear operational purpose**: If the metric request is extremely vague or overly broad
   (e.g., "track every JSON serialization", "count all function calls"), **push back explicitly**:
   explain that it would fire constantly, lacks a bounded dashboard/alert use case, and is likely
   too expensive. Ask what narrower operational question they are trying to answer. Do **not**
   produce a metric file for these requests.

## Step 1: Choose the metric type

| Type             | Use when                                 | Classes                                              |
| ---------------- | ---------------------------------------- | ---------------------------------------------------- |
| **Counter**      | Value only goes up (events, occurrences) | `LongCounterMetric`, `DoubleCounterMetric`           |
| **Gauge**        | Value goes up and down (current state)   | `LongGaugeMetric`, `DoubleGaugeMetric`               |
| **Distribution** | Statistical spread, latencies            | `LongDistributionMetric`, `DoubleDistributionMetric` |
| **Observable**   | Sampled on collection, not pushed        | `ObservableLongCounter`, `ObservableLongGauge`       |

Use `Long` variants for integer counts/durations; use `Double` for fractional values. Prefer
`LongDistributionMetric` for latency — it unlocks `.trackExecutionTime()`.

Choose **Observable** only when the value already lives in some other object and you would otherwise
poll it (e.g. Caffeine `CacheStats`, a connection-pool size). An observable counter takes the
**cumulative** total since process start; the SDK reports the delta between collections, so never
keep your own previous-value state. Everything else in this guide (Steps 3–5) describes synchronous
metrics; observable metrics follow
[their own section](#observable-callback-driven-metrics).

## Step 2: Design the labels carefully

**Labels are the primary cost driver.** Every unique combination of label values creates a separate
Datadog time series. A metric with no labels costs almost nothing; a metric with a high-cardinality
label can cost orders of magnitude more.

**Prefer lower-dimensionality label types:**

| Label type        | Cardinality     | Preference                            |
| ----------------- | --------------- | ------------------------------------- |
| `booleanLabel`    | 2 values        | Best                                  |
| `enumLabel<E>`    | finite, bounded | Strongly preferred                    |
| `statusCodeLabel` | ~63 HTTP codes  | OK                                    |
| `stringLabel`     | unbounded       | Use only if truly bounded in practice |

> **Never** use `longLabel` or `intLabel` — they are deprecated due to cardinality explosion risk.
> Avoid labeling by tokens, IDs, or any user-supplied strings.

For each label the user wants to add, validate cardinality. When the request already names bounded
dimensions (e.g. brand vs retailer, success vs failure), include them in the initial design instead
of asking about each label first. For labels not yet specified, ask interactively:

1. _"What values would this label take?"_ — Get the full list of possible values.
2. _"How many distinct values can this realistically take?"_ — If they can't give a small,
   bounded number, flag it as a cardinality risk before proceeding.
3. _"Is this an enum, a boolean, or a free-form string?"_ — Steer toward the lowest-cardinality
   label type that fits.

Work through labels one at a time. Do not design all labels upfront and then review — catch
cardinality problems at the point each label is proposed.

**Example of what NOT to do — high-cardinality label:**

```kotlin
// ❌ BAD: merchant_id creates millions of time series
object PaymentMetric : LongCounterMetric<PaymentMetric>(...) {
    object Labels : MetricLabels<PaymentMetric>() {
        val MERCHANT_ID = stringLabel("merchant_id")  // DON'T DO THIS
    }
}
```

If you need to debug by merchant, use structured logs instead:

```kotlin
logger.info("Payment processed", CustomLogDetails.metadata("merchantToken" to merchantToken))
```

## Step 3: Create the metric file

Place the file in a `metrics/` subfolder within the relevant project. Name it with upper camel-case
ending in `Metric` (e.g., `CheckoutAttemptMetric.kt`).

Use the template below as the starting point. Fill in:

- The object name and class name (e.g., `CheckoutAttemptMetric`)
- The `name`, `description`, `unit`, and `productArea` in `MetricDefinition`. A `description` that
  doesn't fit on one line is a `"""...""".trimIndent()` raw string, not `+` concatenation
- The labels designed in Step 2 — prefer `enumLabel` and `booleanLabel` over `stringLabel`

```kotlin
package com.faire.mymodule.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CheckoutAttemptMetric : LongCounterMetric<CheckoutAttemptMetric>(
    MetricDefinition(
        name = "faire.checkout.attempt",
        description = "Counts checkout attempts by result and payment method.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.CHECKOUT,

        labels = listOf(
            Labels.RESULT,
            Labels.PAYMENT_METHOD,
        ),
    ),
) {

    enum class Result {
        SUCCESS,
        FAILURE,
    }

    enum class PaymentMethod {
        CREDIT_CARD,
        PAYPAL,
        NET_TERMS,
    }

    object Labels : MetricLabels<CheckoutAttemptMetric>() {
        val RESULT = enumLabel<Result>("result")
        val PAYMENT_METHOD = enumLabel<PaymentMethod>("payment_method")
    }
}
```

Prefer `enumLabel` over `stringLabel` for any label with a known set of values — this bounds
cardinality and makes label values self-documenting.

### Metric name conventions

- Always starts with `faire.`
- Lowercase letters (`a-z`), dots (`.`), and underscores (`_`) only
- Dots separate logical hierarchy: `faire.<service>.<noun>.<qualifier>`
- Never ends with the unit (e.g., don't suffix `.ms`)
- Examples: `faire.checkout.attempt`, `faire.okhttp.external_request.hit`, `faire.jobs.duration`

### MetricDefinition fields

- **`name`** — Datadog metric name (see naming conventions above)
- **`description`** — What this metric tracks and why
- **`unit`** — A `MetricUnit` enum value (e.g., `MILLISECOND`, `UNIT`, `ITEM`, `REQUEST`, `ERROR`). See `com.faire.core.proto.observability.MetricUnit` for all options.
- **`productArea`** — The owning team's `ProductArea` value from `com.faire.core.logging.proto.ProductArea`
- **`labels`** — List of label keys defined in the `Labels` object
- **`withResolution`** — How often the metric is exported, as a `MetricResolution` from
  `com.faire.core.proto.observability` (build dep
  `//protos/src/main/proto/faire/core/observability:faire_observability_metric_resolution_jar`).
  Defaults to `LOW`, which exports every 60s (or at the JVM's interval when that is longer), cutting
  the points sent for the metric by up to 6x, and gets a 20k cardinality limit per instrument
  (`HIGH`: 10k) because its longer delta cycle collects more label combinations. `HIGH` uses the
  JVM's export interval (10s in production, 30s in staging2). Keep the default `LOW` for metrics
  whose monitors and dashboards use windows of 5 minutes or more; opt into `HIGH` only when alerting
  on shorter windows. The tier is fixed at definition time — never choose it at runtime.

  Short-lived JVMs (CLIs, jobs, one-off scripts) that live less than 60s only send `LOW` data in
  the flush at shutdown, so a crash or a `kill -9` loses it.

## Step 4: Add the build dependency

Make sure the `deps` of the target in the project's `BUILD.bazel` include each of these entries: the
library plus the protos the metric file imports (`ProductArea`, `MetricUnit`). Check each one
separately and add any that are missing to the existing `deps` list (keep sorted; don't replace the
list):

```python
"//core/core-observability/src/main/kotlin:core_observability",
"//protos/src/main/proto/faire/logging/core:faire_logging_product_area_jar",
"//protos/src/main/proto/faire/core/observability:faire_observability_metric_unit_jar",
```

## Step 5: Use the metric

No injection needed for synchronous metrics — call directly anywhere the metric is in scope
(observable metrics are registered through Guice instead; see
[Observable metrics](#observable-callback-driven-metrics)):

```kotlin
import com.faire.mymodule.metrics.CheckoutAttemptMetric
import com.faire.mymodule.metrics.CheckoutAttemptMetric.Labels
import com.faire.mymodule.metrics.CheckoutAttemptMetric.Result

// Increment by 1 (preferred for counters):
CheckoutAttemptMetric.increment(
    Labels.RESULT withValue Result.SUCCESS,
    Labels.PAYMENT_METHOD withValue PaymentMethod.CREDIT_CARD,
)

// Record a specific value:
CheckoutAttemptMetric.record(1L,
    Labels.RESULT withValue Result.FAILURE,
    Labels.PAYMENT_METHOD withValue PaymentMethod.PAYPAL,
)
```

### Tracking execution time (LongDistributionMetric only)

```kotlin
RequestLatencyMetric.trackExecutionTime(
    listOf(
        Labels.ENDPOINT withValue "/api/orders",
        Labels.SUCCESS withValue true,
    )
) {
    // code block to measure
}
```

### Setting labels in context

```kotlin
MyMetric.withLabels(listOf(Labels.RESOURCE_NAME withValue "orders")) {
    MyMetric.increment() // labels applied automatically within this block
}
```

Context labels apply to synchronous metrics only. Observable instruments never read context labels,
whichever thread triggers collection, so `withLabels { }` is deliberately not available on them —
pass every label explicitly to `record(...)`.

## Step 6: Testing (usually optional)

Metric assertions in tests are often not worth their weight. Before adding them, ask: _is there
meaningful logic determining which labels get recorded, or could the metric be misconfigured in a
way a test would catch?_ If the metric is recorded unconditionally with fixed label values and no
branching logic, a test adds little value.

When testing metrics is worthwhile — for example, verifying that the right label combination is
recorded across a non-trivial code path — add `@ExtendWith(TestMetricsExtension::class)` to the
test class and use the assertion DSL:

```kotlin
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
internal class CheckoutServiceTest {

    @Test
    fun `records correct result label on successful checkout`() {
        // ... exercise production code ...

        assertThatMetric(CheckoutAttemptMetric)
            .withLabels(
                Labels.RESULT withValue Result.SUCCESS,
                Labels.PAYMENT_METHOD withValue PaymentMethod.CREDIT_CARD,
            )
            .hasCountOf(1)
    }
}
```

Also add to the `deps` of the unit or integration test target in `BUILD.bazel`:

```python
"//core/core-observability/src/testFixtures/kotlin:core_observability",
```

**Assertion methods:**

- **Counters:** `.hasCountOf(n)`
- **Distributions:** `.hasMinValueOf(n)`, `.hasMaxValueOf(n)`, `.hasSumValueOf(n)`
- **Observable counters:** `.hasCountOf(n)` — the cumulative total, matching what the callback reports
- **Gauges / observable gauges:** `.hasValueOf(n)`
- `.withLabels(...)` — filter by specific label values
- `Labels.X.withAnyValue` — wildcard when a specific value doesn't matter
- `.recordedNoMetrics()` — assert nothing was recorded

## Observable (callback-driven) metrics

Use these for state that is **sampled** at collection time instead of pushed at event time. One
`ObservableMetricSource` feeds several instruments from a single sample per collection cycle
(OpenTelemetry `Meter.batchCallback`), so e.g. one `cache.stats()` snapshot drives every cache
instrument consistently.

Observable instruments are instances owned by the source, not static `object`s, so their labels key
on a **label scope** interface rather than on the metric's own type:

```kotlin
internal interface QueueDepthLabelScope : MetricLabelScope {
    object Labels : MetricLabels<QueueDepthLabelScope>() {
        val QUEUE = stringLabel("queue")
    }
}

@Singleton
internal class QueueMetricsObserver @Inject constructor(
    private val queues: QueueRegistry,
) : ObservableMetricSource {
    private val depth = ObservableLongGauge(
        MetricDefinition<QueueDepthLabelScope>(
            name = "faire.queue.depth",
            description = "Current number of pending items per queue.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.PLATFORM,
            labels = listOf(QueueDepthLabelScope.Labels.QUEUE),
        ),
    )

    override val instruments: List<ObservableInstrument<*, *>> = listOf(depth)

    override fun observe() {
        for ((name, queue) in queues.all()) {
            depth.record(queue.size.toLong(), QueueDepthLabelScope.Labels.QUEUE withValue name)
        }
    }
}
```

`stringLabel` is acceptable for `QUEUE` only because its values come from a registry that is fixed
and small per process (the same reason `cache_name` is a string label on the Caffeine
instruments). If the values are not bounded that way, use an `enumLabel` instead (see Step 2).

Register the source from any Guice module — no need to install the declaring module:

```kotlin
bindSet<ObservableMetricSource> { to<QueueMetricsObserver>() }
```

`ObservableMetricsModule` (`core/core-observability/core-observability-lifecycle`, installed by
`FaireMiskServiceModule` and the monolith's `FaireServiceModule`) binds each source to
OpenTelemetry at startup and closes the callbacks on shutdown. Contexts that do not install
`ObservableMetricsModule` (e.g. short-lived CLIs) never register the source.

**Rules:**

- `record(...)` only has an effect inside `observe()`; calling it elsewhere is a no-op.
- Report the cumulative total for counters; never diff it yourself.
- Pass every label explicitly — context labels are not applied (see Step 5).
- Per-measurement ownership: `instrument.withLabelsFrom(productArea).record(...)` overrides the
  definition's `product_area`.
- Only observe objects that actually produce data (e.g. caches built with `recordStats()`);
  observing anything else emits permanently-zero series.
- Every instrument in a source must share one `withResolution`; registering a source that mixes
  `HIGH` and `LOW` fails at startup. Split it into one source per tier instead.

**Testing:** with `@ExtendWith(TestMetricsExtension::class)`, register the source without Guice via
`TestObservableMetricSources.register(source)` (the extension closes it after each test), then use
`assertThatMetric(instrument)` — collecting metrics is what fires the callback.

## Sharing labels across metrics

When multiple metrics need the same label (e.g. `cache_name` on 25+ cache metrics), use a
**label scope**:

```kotlin
// CacheNameLabelScope.kt — shared label definition
internal interface CacheNameLabelScope : MetricLabelScope {
    object Labels : MetricLabels<CacheNameLabelScope>() {
        val CACHE_NAME = stringLabel("cache_name")
    }
}

// CacheReadLatencyMetric.kt — metric opts in and pulls the label à la carte
internal object CacheReadLatencyMetric :
    LongDistributionMetric<CacheReadLatencyMetric>(
        MetricDefinition(
            name = "faire.cache.read.latency",
            description = "Measures per-tier cache read latency by operation.",
            unit = MetricUnit.NANOSECOND,
            productArea = ProductArea.CACHING,
            labels = listOf(Labels.OPERATION, Labels.CACHE_TYPE, Labels.TIER),
            sharedLabels = labelsOf(CacheNameLabelScope.Labels.CACHE_NAME),
        ),
    ),
    CacheNameLabelScope {
    object Labels : MetricLabels<CacheReadLatencyMetric>() {
        val OPERATION = enumLabel<CacheOperation>("operation")
        val CACHE_TYPE = classNameLabel("cache_type")
        val TIER = enumLabel<CacheTier>("tier")
    }
}

// Emit site — use the shared label object, not the metric's own Labels
CacheReadLatencyMetric.record(
    value,
    CacheNameLabelScope.Labels.CACHE_NAME withValue cacheName,
    Labels.OPERATION withValue operation,
)
```

**Rules:**

- Define `interface XLabelScope : MetricLabelScope` with nested `object Labels : MetricLabels<XLabelScope>()`.
  Name it after what the labels describe, not the metric(s) that use it. The
  `MetricLabelScopeNameMustHaveLabelScopeSuffix` detekt rule flags label scope interfaces without the suffix.
- Opt in by adding `, XLabelScope` to the metric's supertype list. Implementing the scope only makes its labels
  type-compatible with the metric; `sharedLabels` is what actually adds them.
- Declare shared labels via `sharedLabels = labelsOf(XLabelScope.Labels.X)` — keep metric-specific labels in `labels`.
- Do **not** put the same label name in both `labels` and `sharedLabels` (validation will fail).
- When mixing self-bound and shared labels in a `List`, use an explicit element type:
  `listOf<MetricLabel<in MyMetric, *>>(...)`.

**Setting label scope labels in context:**

```kotlin
withLabels<CacheNameLabelScope>(
    listOf(CacheNameLabelScope.Labels.CACHE_NAME withValue cacheName),
) {
    CacheReadLatencyMetric.record(latency)
    CacheReadOutcomeMetric.increment()
}
```

Labels set for a label scope are applied only when the recorded metric implements that scope **and** the
label name is in that metric's `sharedLabels` or common-label set. Heterogeneous metrics may share
one scope while selecting different labels; labels the metric did not opt into are not applied.

For a **single** metric, use the instance method — the free `withLabels<MyMetric> { ... }` form is
rejected:

```kotlin
MyMetric.withLabels(listOf(Labels.RESOURCE_NAME withValue "orders")) {
    MyMetric.increment()
}
```

**Known sharp edge:** because `BaseMetric : MetricLabelScope`, binding a label to a framework supertype
(e.g. `MetricLabels<BaseMetric<*, *>>`) would make it accepted by every metric. Always bind shared
labels to a narrow label scope like `CacheNameLabelScope`.
