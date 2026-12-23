---
name: migrate-metrics-client
description: >
  Convert legacy Kotlin backend MetricsClient instrumentation to Faire's Metrics 2.0 framework
  without silently changing existing Datadog series. Use this skill whenever asked to migrate,
  replace, modernize, remove, or clean up MetricsClient, FakeMetricsClient, or MetricsClient's
  StatsD-backed APIs such as incrementCounter, increaseCounter, addGaugeMeasure,
  addDistributionMeasureV2, addRunnableMeasureV2, trackExecutionTimeV2, addSuccess, or addFailure.
  Also use it when removing MetricsClient injection or reviewing a MetricsClient-to-Metrics-2.0
  migration. Do not use it for raw StatsD outside MetricsClient or for a brand-new metric with no
  legacy call site; use the metrics skill for new metrics.
disable-model-invocation: true
metadata:
  product_area: OBSERVABILITY
  id: 4974ffa6-9e7f-4417-af91-d7b6b441688a
  version: 3
---

# Migrate MetricsClient to Metrics 2.0

Treat a metric migration as a data-contract migration. Existing dashboards, monitors, notebooks,
and SLOs depend on the emitted metric name, type, numeric scale, and label keys and values. A tidy
new schema is not compatible if it creates a different Datadog series.

## Read first

Read [`metrics`](../metrics/SKILL.md) before designing or implementing the Metrics 2.0 object. That
skill owns the current framework's metric classes, definitions, label APIs, file placement,
dependencies, recording APIs, and test helpers. Do not repeat those instructions here.

After consulting `metrics`, return to this skill and re-apply `Stop before coding` and
`Resolve legacy transformations` before producing code. Those migration rules must be the final
decision layer.

This migration skill takes precedence when current-framework defaults conflict with compatibility:

1. Preserve an existing metric even when a new metric would not pass the new-metric usefulness
   gate.
2. Preserve the effective legacy metric name instead of renaming it to the preferred `faire.*`
   convention. Use the legacy-name allowlist when required.
3. Use explicit recording or timing when a Metrics 2.0 convenience helper changes legacy scale or
   exception-path behavior.

For detailed legacy API behavior and conversion hazards, read
[`references/migration-reference.md`](references/migration-reference.md).

## Compatibility contract

Before editing, inventory the effective production contract:

| Contract field | Preserve                                                                      |
| -------------- | ----------------------------------------------------------------------------- |
| Name           | The name after every legacy helper and `MetricName.normalized` transformation |
| Instrument     | Counter, gauge, or distribution                                               |
| Value          | Numeric value and scale, including fractional seconds                         |
| Label schema   | Rendered label keys, presence or absence, and values                          |
| Context        | API-specific context and ownership labels                                     |

Do not infer compatibility from the source literal alone. `addSuccess`, runnable timing helpers,
custom runnable names, environment-separated distributions, and the legacy tag renderer all
transform their inputs before emission.

Classify the migration before changing files:

- **Exact**: Metrics 2.0 can preserve the full contract.
- **Safety exception**: the legacy series has an egregious high-cardinality label such as a product,
  order, user, or request token. Remove that label, explain the intentional compatibility break,
  and suggest structured logging for per-entity diagnosis.
- **Ownership exception**: Metrics 2.0 adds static product-area and pod labels that legacy metrics
  emitted only conditionally. Proceed with the best-supported `ProductArea`, but explicitly
  document any added or changed ownership tags as a compatibility break.
- **Blocked**: there is no bounded static Metrics 2.0 representation that preserves behavior. Stop
  without editing and report the blocker.

## Stop before coding

Check hard stops before proposing a metric object. Stop without editing when exact behavior depends
on:

- an open-ended or impractically large interpolated metric name or label key
- a non-default sampling rate
- `useSeparatedEnvironmentNaming = true`
- a counter delta that can be negative
- negative values recorded into a distribution
- reserved or duplicate legacy labels without an exact Metrics 2.0 representation
- `addSuccess` or `addFailure` under a non-empty legacy label context, which duplicates context
  labels in production
- `recordEvent`, which emits a DogStatsD event rather than a metric
- reflective `MetricProxy` instrumentation
- timing behavior whose numeric scale or exception-path recording cannot be reproduced
- any wrapper whose effective name, labels, type, or numeric scale cannot be proven

For a hard stop, do not output migration code. Start with `Migration blocked`, identify the exact
call site and incompatible behavior, state that no files changed, and offer only the smallest
choices: retain the legacy call, define a bounded replacement, or intentionally change the
contract.

## Resolve legacy transformations

Calculate the production name before creating a Metrics 2.0 object:

- Ordinary counters, gauges, and distributions emit `MetricName(input).normalized`; preserve that
  result rather than the source literal. For example, `incrementCounter("shipping-label.created",
SafeMetricLabel("label.Source", source))` becomes a `LongCounterMetric` named
  `shipping_label.created`, requires that exact `LEGACY_METRIC_NAMES` entry, and retains the
  `label.Source` key.
- `addSuccess(input)` and `addFailure(input)` emit the normalized form of
  `faire_${input.lowercase()}_success_failure_count`, not `input`. Preserve that name, allowlist it
  because it starts with `faire_` rather than `faire.`, and record a lowercase `result` label.
- Runnable helpers emit `faire.runnable.<lower_snake_case_class>.distribution` or
  `faire.runnable.<custom_name>.distribution`. For example, `trackExecutionTimeV2<OrderExporter>`
  emits `faire.runnable.order_exporter.distribution` with `method_name`; preserve it with
  `DoubleDistributionMetric`, `MetricUnit.SECOND`, and explicit `Clock` timing.

Never use `DoubleDistributionMetric.trackExecutionTime` to replace `trackExecutionTimeV2`: the
legacy helper records in `finally`, while the Metrics 2.0 helper records only on success. Use
`Clock.timeAction(action, runWithStopwatch)` and call `DoubleDistributionMetric.record` from the
stopwatch callback after dividing elapsed milliseconds by `1000.0`.

## Migration workflow

### 1. Find the complete legacy surface

Search the requested scope for:

- `MetricsClient` constructor parameters, fields, and method calls
- MetricsClient extension functions and wrappers
- `withLabelContext` surrounding the target calls
- tests using `FakeMetricsClient` or legacy test modules
- Guice bindings and build dependencies that become unused
- every call site emitting the same effective metric name

Migrate a coherent metric family together. Leaving another producer on the legacy framework is
acceptable only when both paths intentionally emit the same contract. Do not leave both old and new
recording calls at one call site because that double-counts.

### 2. Derive the emitted legacy contract

Trace the selected API through the real `DatadogMetricsClient` implementation:

1. Resolve constant concatenation and helper-generated names.
2. Apply `MetricName.normalized` and any API-specific name transformation.
3. Record whether the instrument receives an integer or double value.
4. Determine the numeric unit and whether the helper rescales the value.
5. Render each legacy label key and value as Datadog receives it.
6. Include labels inherited from `withLabelContext`.
7. Check `sampleRate` and `useSeparatedEnvironmentNaming`, including non-default arguments hidden
   in wrappers.
8. Determine whether the legacy helper records when the instrumented action throws.
9. Determine whether `METRICS_PRODUCT_AREA_ENABLED` and action scope added legacy ownership labels,
   then compare those labels with the static Metrics 2.0 `ProductArea`.

If the effective contract cannot be established from the implementation and call sites, stop and
identify the missing information instead of guessing.

### 3. Resolve interpolation before creating objects

Metrics 2.0 definitions require static metric names and label keys.

- Resolve compile-time constants and deterministic helper output.
- For a small, closed set, define one static metric object per concrete name or label schema. A
  boolean embedded in a name becomes exactly two objects whose names preserve the legacy `true` and
  `false` suffixes.
- A dynamic label value is not itself a blocker when its key is static and its value set is small
  and bounded. Represent it with the appropriate typed label from the `metrics` skill.
- Remove an unbounded entity identifier label under the safety exception above.
- For an open-ended or impractically large set of metric names or label keys, stop without editing.
  Tell the user which expression is dynamic and ask them to choose whether to leave it legacy,
  adopt a bounded replacement, or intentionally break dashboard compatibility.

Do not turn an interpolated metric-name segment into a label automatically. That changes the series
queried by existing dashboards even when the resulting schema appears cleaner.

### 4. Define the Metrics 2.0 metric

Use the `metrics` skill for the object structure and APIs, with these migration constraints:

- Set `MetricDefinition.name` to the exact effective legacy name.
- If that name does not start with `faire.`, add the exact normalized name to
  `LEGACY_METRIC_NAMES` in
  `core/core-observability/src/main/kotlin/com/faire/core/observability/metrics/MetricValidations.kt`.
  The `faire.` requirement applies to metric names, not label names.
- Preserve legacy capitalization and separators when they survive normalization. Do not lowercase
  or otherwise modernize an allowlisted name.
- Preserve label key spelling, punctuation, and casing, even when the key is unconventional.
- Prefer a typed label only when its emitted value matches the legacy value. In particular, verify
  class-name and method-name helpers because the two frameworks format them differently.
- Use optional Metrics 2.0 labels when the legacy key is absent on some emissions.
- If a legacy label key is reserved or duplicated, use an equivalent framework-provided common
  label only when it emits the same key and value; otherwise stop.
- Preserve the numeric scale. Legacy runnable timers require `DoubleDistributionMetric` with
  `MetricUnit.SECOND`, but their exception-path behavior also requires explicit timing and
  `record`; see the migration reference.
- Choose a semantic `MetricUnit` without rescaling values that the legacy API recorded directly.

Infer `ProductArea` in this order:

1. A nearby Metrics 2.0 metric for the same feature
2. `@TagProductArea` on the enclosing action, class, or package facade
3. The module's service boundary or ownership metadata
4. The dominant product area used by nearby production loggers and metrics

Use the strongest available evidence and mention a low-confidence inference in the final summary.
Do not block an otherwise exact migration solely because ownership evidence is imperfect.

Metrics 2.0 always derives product-area and pod common labels from `MetricDefinition.productArea`.
The legacy client adds ownership labels only when `METRICS_PRODUCT_AREA_ENABLED` is enabled, whose
default is false, and then uses the runtime action-scoped product area. Classify ownership as exact
only when every migrated producer already emits the same ownership tag map. Otherwise:

- choose `ProductArea` using the evidence order above because Metrics 2.0 requires it
- state which ownership labels will be added or changed
- identify the resulting series split as an explicit compatibility break
- do not describe the overall migration as exact

### 5. Rewrite call sites atomically

Replace each legacy emission with the static metric object:

- use `increment`, `record`, or `withLabels` as directed by the `metrics` skill
- use `trackExecutionTime` only when its exception-path recording behavior matches the legacy
  overload; legacy runnable timers need `Clock.timeAction` with a stopwatch callback that records
  fractional seconds in `finally`
- pass every required label and preserve optional-label absence
- keep control flow, exception behavior, and timing boundaries unchanged
- avoid moving external calls into or out of transactions

Remove a `MetricsClient` constructor parameter, field, module dependency, and import only after its
last use in that scope is gone. Do not broaden the migration to unrelated metrics merely to remove
an injection point.

### 6. Update meaningful tests

Follow the `metrics` skill's guidance on whether a metric assertion is valuable.

When an existing test verifies metric behavior:

- replace `FakeMetricsClient` inspection with `TestMetricsExtension` and `assertThatMetric`
- preserve assertions for names, branches, values, and label combinations that carry logic
- remove legacy fake bindings only after no test in the affected injector uses them

Do not add assertions for unconditional recording solely to prove that Metrics 2.0 itself works.

### 7. Validate and report

Run targeted formatting, lint, compilation, and tests for every affected module using its active
build workflow. Verify that:

- no migrated call site still records through `MetricsClient`
- the new definition uses the effective legacy name
- every non-`faire.` name is present exactly once in the legacy allowlist
- labels retain their effective keys and values except for explicitly removed unsafe labels
- timing and distribution values retain their legacy scale
- timed metrics record on the same success and exception paths as the legacy helper
- added or changed Metrics 2.0 ownership labels are documented as a compatibility break
- constructor and build dependency cleanup did not affect unrelated users

In the final response, list the preserved metric names and labels, allowlist additions, removed
unsafe labels, inferred product area, ownership-label compatibility break, validation run, and any
remaining legacy producers.

## Completion checklist

- [ ] Read the `metrics` skill
- [ ] Inventory the effective emitted contract
- [ ] Classify the migration as exact, safety exception, or blocked
- [ ] Preserve normalized names, instrument type, scale, and safe labels
- [ ] Preserve success-path and exception-path recording behavior
- [ ] Add exact non-`faire.` names to the legacy allowlist
- [ ] Infer and set `ProductArea`
- [ ] Compare legacy and Metrics 2.0 ownership labels and disclose any series split
- [ ] Replace call sites without dual-recording
- [ ] Remove only genuinely unused legacy injection and dependencies
- [ ] Migrate meaningful metric assertions
- [ ] Run targeted validation and summarize compatibility
