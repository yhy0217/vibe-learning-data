# MetricsClient Migration Reference

Use this reference only after reading the migration workflow and the
[`metrics`](../../metrics/SKILL.md) skill. It documents legacy emission behavior and compatibility
hazards; the `metrics` skill remains the source of truth for Metrics 2.0 construction.

## Legacy API mapping

| Legacy API                                | Effective behavior                                                                                   | Metrics 2.0 direction                                      | Compatibility check                                                           |
| ----------------------------------------- | ---------------------------------------------------------------------------------------------------- | ---------------------------------------------------------- | ----------------------------------------------------------------------------- |
| `incrementCounter`                        | StatsD counter incremented by 1                                                                      | `LongCounterMetric.increment`                              | `sampleRate` must be 1.0                                                      |
| `increaseCounter` with `Int`              | StatsD counter changed by the integer value                                                          | `LongCounterMetric.record`                                 | Prove values are non-negative; otherwise stop                                 |
| `increaseCounter` with `Double`           | StatsD counter changed by the double value                                                           | `DoubleCounterMetric.record`                               | Prove values are non-negative and preserve fractions; sample rate must be 1.0 |
| `addGaugeMeasure`                         | StatsD gauge records a `Double`                                                                      | `DoubleGaugeMetric.record`                                 | Do not narrow to `Long` because current values look integral                  |
| `addDistributionMeasureV2` with a value   | StatsD distribution records the supplied `Double`                                                    | `DoubleDistributionMetric.record`                          | Preserve value and stop if negative values are possible                       |
| `addDistributionMeasureV2` with an action | Records elapsed time only when the action succeeds                                                   | Explicit timing followed by `record`                       | Preserve the selected scale and success-only recording                        |
| `addRunnableMeasureV2`                    | Records supplied milliseconds divided by 1000                                                        | `DoubleDistributionMetric.record` with `MetricUnit.SECOND` | Preserve fractional seconds and optional `method_name` presence               |
| `trackExecutionTimeV2` variants           | Times the action and records in `finally`, including failures                                        | `Clock.timeAction` callback plus distribution `record`     | Built-in double `trackExecutionTime` is not equivalent                        |
| `addSuccess` / `addFailure`               | Rewrites the name and adds `result:success` or `result:failure`                                      | Counter with a bounded result label                        | Stop when legacy context is non-empty because production duplicates it        |
| `withLabelContext`                        | Adds thread-local labels to most nested legacy emissions                                             | Metric-specific `withLabels` blocks                        | Inspect the called API because context behavior is not uniform                |
| `addMeasureForModelV2`                    | Runnable distribution with `method_name` and `file_name`                                             | Runnable-compatible distribution                           | Drop an unbounded filename under the safety exception                         |
| `addPerformanceMeasureV2`                 | Records `faire.web.performance.distribution` in fractional seconds with `metric` and `suffix` labels | Dedicated distribution if both dimensions are bounded      | It ignores context; do not migrate open-ended browser values                  |
| `recordEvent`                             | Emits a DogStatsD event                                                                              | No Metrics 2.0 equivalent                                  | Stop                                                                          |
| `MetricProxy`                             | Reflectively times method calls and may record paid API calls                                        | No direct static conversion                                | Stop                                                                          |

The legacy implementation is the final authority. Re-read
`core/core-logging/src/main/kotlin/com/faire/metrics/datadog/DatadogMetricsClient.kt` when a wrapper
or overload is not represented above.

## Effective metric names

### Normal counters, gauges, and distributions

The legacy client records `MetricName(input).normalized`, not the raw input.

Normalization:

- retains ASCII letters, digits, `_`, and `.`
- preserves uppercase letters
- replaces other separator runs with `_`
- compresses adjacent separators
- removes unsupported characters before the first and after the last letter or digit

Calculate the normalized result and use that exact value in `MetricDefinition.name`. Metrics 2.0
validates that a definition is already normalized.

### Success and failure

`addSuccess(MetricName(input))` and `addFailure(MetricName(input))` first produce:

```text
faire_<lowercase input>_success_failure_count
```

They then normalize that result and add a `result` label whose value is `success` or `failure`.
Preserve this rewritten name. It begins with `faire_`, not `faire.`, so an exact legacy-name
allowlist entry is required.

Do not replace the two outcomes with different metric names. The existing production series uses
one rewritten name and a result label.

### Runnable timing

Without a custom name:

```text
faire.runnable.<lower_underscore simple class name>.distribution
```

With a custom name:

```text
faire.runnable.<custom name>.distribution
```

The result is normalized before recording. A non-blank task or method name adds the `method_name`
label; a blank name omits the label entirely.

Runnable helpers convert milliseconds to fractional seconds. Preserve that behavior with a
`DoubleDistributionMetric` and `MetricUnit.SECOND`. A `LongDistributionMetric` in seconds truncates
sub-second durations and is incompatible. A millisecond metric under the same name changes the
numeric scale by 1000 and is also incompatible.

### Exception-path timing

The timing wrappers do not all record on the same paths:

- `addDistributionMeasureV2(..., action)` invokes the action before recording, so an exception
  produces no metric.
- `trackExecutionTimeV2` and `simpleTrackExecutionTimeV2` use the two-callback `Clock.timeAction`;
  its stopwatch callback runs in `finally`, so they record even when the action throws.
- `LongDistributionMetric.trackExecutionTime` records in `finally`.
- `DoubleDistributionMetric.trackExecutionTime` records only after a successful action.

Preserving a runnable series therefore requires explicit timing:

1. Use `Clock.timeAction(action, runWithStopwatch)`.
2. In the stopwatch callback, convert elapsed milliseconds to seconds with floating-point
   division.
3. Call the `DoubleDistributionMetric.record` API with the preserved labels.

For a generic action distribution that previously recorded only on success, time the action and
record afterward. Do not use a `trackExecutionTime` helper that records in `finally`.

### Environment-separated distributions

When `useSeparatedEnvironmentNaming` is true, the legacy client appends the environment to the
normalized name:

```text
<normalized name>.<environment>
```

Metrics 2.0 has no equivalent static definition for the environment-dependent suffix. Stop and
report this parameter rather than dropping the suffix or turning it into a label.

## Legacy-name allowlist

Metrics 2.0 normally requires a metric name to start with `faire.`. Existing names that violate
that convention can retain continuity through the private `LEGACY_METRIC_NAMES` list in:

```text
core/core-observability/src/main/kotlin/com/faire/core/observability/metrics/MetricValidations.kt
```

Add the exact effective normalized name. Do not:

- add the source expression or unnormalized literal
- add a prefix or wildcard
- rename the metric merely to avoid the allowlist
- expose or reference the private list as a public API

If static expansion produces two names, such as boolean interpolation, allowlist both exact names
when both violate the prefix rule.

## Label compatibility

Metrics 2.0 label names do not need a `faire.` prefix. They must be non-empty, non-reserved, and
unique within the definition. Migration compatibility additionally requires preserving the
legacy-rendered key and value.

| Legacy label                          | Legacy value behavior                                                      | Migration guidance                                                                            |
| ------------------------------------- | -------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------- |
| `SafeMetricLabel`                     | Enum name lowercased by default                                            | `enumLabel` when lowercasing and value set match                                              |
| `BooleanMetricLabel`                  | String `true` or `false`                                                   | `booleanLabel` when the Datadog series remains equivalent                                     |
| `UnsafeMetricLabel`                   | Supplied string                                                            | Use a bounded `stringLabel` only after cardinality review                                     |
| `HttpCodeMetricLabel`                 | Validated status code rendered as a string                                 | `statusCodeLabel` when the resulting Datadog value matches                                    |
| `SnakeCaseSimpleClassNameMetricLabel` | Qualified name without its package converted to snake case                 | Preserve the rendered string; `classNameLabel` is not equivalent                              |
| `ClassNameMetricLabel`                | Qualified class name without its package, preserving nested names and case | Preserve the rendered string; `classNameLabel` lowercases a simple name and is not equivalent |

The legacy Datadog renderer replaces `:`, `|`, `,`, `#`, and newlines in label keys and values with
`_`. Metrics 2.0 does not reuse that renderer. When those characters are possible, define and
record the already-rendered equivalent. Stop if exact value rendering cannot be retained safely.

Do not clean up unconventional keys such as mixed case, dots, or hyphens during migration.
Dashboards query the emitted key, not the Kotlin property name.

Metrics 2.0 rejects reserved and duplicate definition keys. If a framework common label emits the
same reserved key and value, rely on that common label instead of redefining it. Otherwise stop.
When a key is present on only some legacy emissions, use the corresponding optional label API.

### Context labels

Do not assume `withLabelContext` affects every API uniformly:

- counters, gauges, direct distributions, runnable distributions, model measures, and events read
  the context
- `addPerformanceMeasureV2` ignores it
- `addSuccess` and `addFailure` read the same context twice, producing duplicate tags
- action-scoped product-area tags join the context only when the legacy rollout setting is enabled

`METRICS_PRODUCT_AREA_ENABLED` defaults to false, so many legacy series have no ownership labels.
When enabled, the legacy client derives ownership from runtime action scope. Metrics 2.0 instead
always derives product-area and pod common labels from the definition's static `ProductArea`.

Infer the static owner using the main workflow, compare the complete legacy and Metrics 2.0
ownership tag maps for every producer, and classify any added or changed tags as an explicit
compatibility break that can split the Datadog series. Stop on duplicate context tags that cannot
be represented exactly.

### High-cardinality safety exception

Do not carry entity-level identifiers into Metrics 2.0, including:

- product, order, brand, retailer, user, or request tokens and IDs
- filenames or URLs from an open-ended source
- timestamps
- arbitrary user input

Remove the unsafe label, retain the bounded labels, and explicitly report that the resulting series
cannot preserve queries grouped or filtered by the removed key. Recommend structured logs for the
identifier. Renaming, hashing, or truncating the value does not make its cardinality safe.

## Static expansion for interpolation

An interpolated name or key is migratable only when all possible concrete values are easy to
enumerate and remain small.

For a boolean in the name:

```text
legacy: checkout.requesting.count_<eligible>
objects:
  checkout.requesting.count_true
  checkout.requesting.count_false
```

Select the corresponding static object at the call site. Do not replace `eligible` with a label,
because that abandons the two existing names.

The same approach can work for a small stable enum. Prefer an explicit exhaustive branch so a new
enum value creates a compile-time decision rather than silently inventing a metric name.

Stop when the name or key contains:

- a runtime or configuration-derived token, ID, filename, URL, timestamp, feature name, setting
  name, or arbitrary string
- an enum or collection too large to make one object per value reasonable
- values loaded from configuration or an external system
- a set whose future additions would create new series without an exhaustive code change

Use this blocker format:

```text
Migration blocked
- Call site: <path and symbol>
- Legacy contract: <effective name, type, unit, and labels>
- Incompatibility: <dynamic expression or unsupported behavior>
- Choices: leave legacy; define a bounded replacement; intentionally change the contract
- Files changed: none
```
