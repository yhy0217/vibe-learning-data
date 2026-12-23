---
name: logging
description: >
  Add Faire-compliant logging to Kotlin code. Use when adding logging to new
  Kotlin code, reviewing code that uses non-Faire loggers (SLF4J, KotlinLogging,
  Log4j, Timber, java.util.logging, or any other external logger), or when
  someone asks "how should I log X" in a Kotlin backend context. Also trigger
  when code is emitting logs and you need to choose between Logger, SlowLogger,
  or Invariant, or when a code review surfaces logging that should be replaced
  or removed. Trigger even if the user hasn't explicitly said "logging" — if
  they're adding observability, instrumenting a new code path, or asking about
  how to surface information from their service, this skill applies.
paths:
  - "**"
metadata:
  id: cb945898-745a-41a3-bfa4-2551c089ab1d
  version: 4
  product_area: OBSERVABILITY
---

# Kotlin Logging at Faire

## Before you add a log, ask yourself: should this log exist at all?

Faire ingests and indexes logs **without sampling** by default. Every log line
you write costs real money at production volume. The most efficient log is the
one that never gets written.

Before reaching for `logger.info(...)`, pause and consider:

- **Is this log actionable?** If nobody will ever search for it, filter on it,
  or act on it, it probably shouldn't exist. "Entering method X" logs are
  almost never worth their cost.
- **Could a metric serve this better?** Metrics are significantly cheaper to
  ingest. A log saying "processed 42 items" is almost always better as a counter.
- **Will this add noise?** Every unnecessary log makes the important logs harder
  to find. High-signal logs lose value when surrounded by low-signal ones. If a
  log fires constantly and never prompts action, it's noise — remove it.
- **Will this fire frequently?** A log inside a tight loop or a high-QPS
  endpoint can generate millions of lines per hour. Use `SlowLogger` or a metric
  instead.

Only after concluding that a log is genuinely the right tool should you
continue to the implementation below.

---

## When reviewing existing logging code

Call out each issue independently. Do not stop after the first mechanical fix.
Review in this order:

1. **Should the log exist?** Recommend deleting noisy happy-path logs, duplicate
   start/finish logs, and per-item logs in loops. If a log should be deleted, say
   that first rather than only rewriting it with better metadata.
2. **Is the primitive right?** Use `Invariant` for impossible bugs,
   `SlowLogger` for repeated high-volume conditions, and `Logger` for ordinary
   actionable logs.
3. **Is sensitive data present?** Remove PII such as email addresses entirely;
   do not move it into metadata.
4. **Is the implementation Faire-compliant?** Replace external logging
   frameworks, avoid string interpolation, and use `CustomLogDetails` for
   ad-hoc metadata that remains after pruning unnecessary logs.
5. **Would a metric be better?** For throughput, counts, and confirmation that a
   handler ran, recommend a metric counter instead of info-level logs.

When reviewing code with both start and completion happy-path logs, explicitly
question whether both are useful. Completion logs often add little observable
value unless they include actionable failure context or mark an important
lifecycle boundary.

---

## The three logging primitives

When answering **"how should I set up logging?"** for a new service, consumer, or
code path, always mention all three primitives and when each applies:

1. **`Logger.getLogger(ProductArea.X)`** — the default structured logger for
   actionable lifecycle events (use sparingly).
2. **`SlowLogger`** — wrap the logger for high-volume or repeated conditions
   (e.g. per-message processing in a Kafka consumer) to throttle noise.
3. **`Invariant`** — for impossible-state bugs that should never happen and
   warrant on-call alerting.

### 1. `Logger` — the standard choice

**Location:** `core/core-logging/src/main/kotlin/com/faire/core/logging/Logger.kt`

`Logger` is Faire's structured logging class. It serializes log metadata as
JSON so every field is indexable in Datadog. Always use it — never import
SLF4J, KotlinLogging, Log4j, or any other logging framework directly.

**Creating a logger:**

```kotlin
// Private top-level val within the file — never in a companion object
private val logger = Logger.getLogger(ProductArea.MY_AREA)
```

Every logger requires a `ProductArea`. This is how logs are attributed to
teams for cost tracking and alerting. Pick the area that owns the code.

**The four log levels — use them precisely:**

| Level   | When to use                                                                                            |
| ------- | ------------------------------------------------------------------------------------------------------ |
| `error` | Something actually failed. Someone may need to wake up.                                                |
| `warn`  | Unexpected but recoverable. Worth knowing, not worth paging.                                           |
| `info`  | A genuinely important lifecycle event. Use sparingly.                                                  |
| `debug` | Verbose diagnostic info. Debug logging is almost never enabled — only in rare targeted investigations. |

**Structured metadata — always prefer this over string templating:**

```kotlin
// BAD: value is buried in a string, can't be filtered or aggregated
logger.info("Order ${orderId} failed with status ${status}")

// GOOD: values are queryable fields in Datadog
logger.info(
  "Order failed",
  CustomLogDetails.metadata("orderId" to orderId, "status" to status),
)
```

The metadata map is not optional decoration — it's the whole point of
structured logging. If you find yourself using string interpolation to embed
variable values into the message, move those values into the metadata map and
make the message a static string.

### Ad-hoc metadata: use the `custom_log_details.` prefix

**Location:** `core/core-logging/src/main/kotlin/com/faire/core/logging/CustomLogDetails.kt`

When adding one-off diagnostic fields to a log line, **never** pass raw keys
like `"error"`, `"message"`, or `"productId"` directly in `mapOf(...)`. Those
names collide with reserved log metadata (`LogMetadataKeys`), MDC context, and
Datadog attribute remapping — your values may be dropped or overwritten.

Always wrap ad-hoc metadata with `CustomLogDetails`:

```kotlin
import com.faire.core.logging.CustomLogDetails

logger.warn(
  "failed to update product",
  CustomLogDetails.metadata(
    "productId" to productId,
    "error" to e.message.orEmpty(),
  ),
)
// Emits keys: custom_log_details.productId, custom_log_details.error
```

- **`CustomLogDetails.metadata("field" to value, ...)`** — preferred vararg form;
  prefixes every key with `custom_log_details.` (see
  `LogMetadataKeys.CUSTOM_LOG_DETAILS_PREFIX`). A `metadata(mapOf(...))` overload
  exists when building the map dynamically.
- **`CustomLogDetails.key("fieldName")`** — when building a map manually or
  adding a single field.

Search in Datadog with the full prefixed name, e.g.
`@custom_log_details.productId:abc`.

Use `LogMetadataKeys` constants (e.g. `LogMetadataKeys.BRAND_ORDER_TOKEN`) for
well-known, cross-cutting fields — do not re-prefix those. Reserve
`CustomLogDetails` for local, ad-hoc diagnostic context.

Metadata values are serialized as JSON, so nested objects and data classes
become nested JSON objects in Datadog. Keep metadata small: Faire pays for log
ingestion by volume, so avoid logging large collections, full entity objects, or
anything that could grow unboundedly. Prefer scalar identifiers (tokens, IDs,
counts, enum values) over deeply nested structures.

**Plain overloads by default, lambdas only for expensive work:**

Use the plain `String` / `Map` overloads. Never wrap a constant message, or cheap
metadata such as tokens, IDs, and `e.message`, in a lambda:

```kotlin
// BAD: the lambda buys nothing for a constant string
logger.warn(e) { "Pill-binding lookup failed" }

// GOOD
logger.warn(e, "Pill-binding lookup failed", CustomLogDetails.metadata("retailerToken" to retailerToken))
```

The supplier overloads skip the lambda when the level is disabled (mostly
`debug`), so reserve them for metadata or messages that are expensive to build.
`Logger` has no overload that mixes a plain message with a metadata supplier, so
the message is a lambda too in that case:

```kotlin
logger.debug({ "Item state" }, { CustomLogDetails.metadata("state" to item.computeExpensiveSummary()) })
```

---

### 2. `SlowLogger` — for high-traffic or repeated conditions

**Location:** `core/core-logging/src/main/kotlin/com/faire/core/logging/SlowLogger.kt`

`SlowLogger` wraps a `Logger` and adds per-key throttling. For a given key,
the first call always logs; subsequent calls within the interval are silently
dropped. The default interval is 1 minute.

Use `SlowLogger` when:

- A condition may recur at high frequency (e.g., inside request handling, DB
  query paths, or event processing)
- You want to know the condition is happening without flooding Datadog

`SlowLogger` only has supplier overloads, so even a constant message goes in a
lambda. That is the price of throttling, not a pattern to copy: a failure that
is not expected to repeat at high volume gets a plain
`logger.warn(e, "...", metadata)` instead.

```kotlin
private val logger = Logger.getLogger(ProductArea.MY_AREA)
private val slowLogger = SlowLogger(logger) // default: 1 minute throttle

fun processItem(item: Item) {
  try {
    // ... process logic
  } catch (e: Exception) {
    // Won't spam — at most one log per minute per key
    slowLogger.warn("malformed-item", e, { "Received malformed item" }) {
      mapOf("itemId" to item.id, "type" to item.type)
    }
  }
}
```

**Key selection matters.** Each unique `key` string maintains its own throttle
window. Use a key that identifies the _type_ of event, not the specific
instance — otherwise you defeat the throttling:

```kotlin
// BAD: each unique orderId gets its own throttle window → still spammy
slowLogger.warn("slow-query-${orderId}") { "..." }

// GOOD: one throttle window for all slow queries of this type
slowLogger.warn("slow-query-order-lookup") { "..." }

// BAD: webhookId/attempt in the key → one throttle window per webhook, still spammy
slowLogger.warn("webhook-retry-${webhookId}-attempt-${attempt}") { "..." }

// GOOD: static key for all webhook delivery retries
slowLogger.warn("webhook-delivery-retry") { "..." }
```

**Answering "log flooding" questions** (high-volume retry/warning logs): always
cover all three points in your response:

1. Recommend **`SlowLogger`** — not Datadog filters, log-level downgrades alone,
   or sampling hacks.
2. Use a **static** throttle **key** that identifies the **type of event** (the
   same key for all occurrences of that condition).
3. Warn against **dynamic** keys containing `webhookId`, `attempt`, or other
   per-instance IDs — each unique key gets its own throttle window and **defeats**
   throttling.

---

### 3. `Invariant` — for bugs that should never happen

**Location:** `core/core-observability/src/main/kotlin/com/faire/core/observability/invariant/Invariant.kt`

`Invariant` is for conditions that represent **true bugs** — states your code
guarantees can't occur, but you want to be alerted if they somehow do. It
goes beyond logging: it also annotates the active tracing span with error
information and increments the `faire.invariant_violation` metric, which is
used for alerting.

When recommending `Invariant`, include all of these points:

- Use `invariant.recordInvariantViolation(...)` (or
  `recordInvariantViolationWithKey(...)` when grouping related violations).
- It is not just a log: it annotates the active tracing span and emits the
  `faire.invariant_violation` metric for tracking.
- Contrast with expected failures: timeouts, retries, rate limits, and upstream
  errors are normal operational conditions — use `SlowLogger` or `logger.warn`
  for those, not `Invariant`.
- Do not use `Invariant` for expected failures; reserve it for states your code
  guarantees cannot happen.

**Answering "impossible null" questions** (schema-guaranteed non-null field is
null): always cover all four points in your response:

1. Recommend `Invariant` — frame it as a **true bug** that **should never**
   happen; the database **schema** guarantees the field is non-null.
2. Explain observability: `Invariant` annotates the active tracing **span** and
   increments the `faire.invariant_violation` **metric** (not just a log line).
3. Show the call pattern, e.g. `recordInvariantViolationWithKey(...)`.
4. **Contrast with expected failures**: timeouts, retries, rate limits, and
   upstream errors are **expected** operational conditions — use `SlowLogger` or
   `logger.warn` for those, not `Invariant`.

Internally it uses `SlowLogger` for throttling and logs at ERROR.

**Creating via injection (preferred):**

```kotlin
private val logger = Logger.getLogger(ProductArea.MY_AREA)

class MyService @Inject constructor(
  private val invariantFactory: Invariant.Factory,
) {
  private val invariant = invariantFactory.create(logger)
}
```

**Usage:**

```kotlin
// Auto-derives throttle key from call-stack location:
invariant.recordInvariantViolation("Expected non-null token but got null")

// Explicit key — use when you want to group related violations:
invariant.recordInvariantViolationWithKey(
  "order-missing-brand-token",
  "Order has no brand token: ${order.id}",
)

// Schema-guaranteed non-null field unexpectedly null (on-call should investigate):
invariant.recordInvariantViolationWithKey(
  "order-required-field-null",
  "Required field was null despite non-null schema guarantee",
)
```

**When NOT to use `Invariant`:**

- Expected failures: timeouts, retries, rate limits, upstream errors → use
  `SlowLogger` or handle the error properly
- Conditions that happen in normal operation, even rarely → use `warn` or
  `SlowLogger`
- Anything you'd call a "known issue" rather than a bug → Invariant fires
  alerts; use it only when the situation genuinely warrants investigation

---

## Sensitive data — never log it

Never include in log messages or metadata:

- Passwords, secrets, API keys, tokens used for authentication
- PII: email addresses, names, phone numbers, addresses, payment data
- Session identifiers that could be replayed

If you need to log a reference to a sensitive entity, log an opaque internal
ID or token (e.g., a DB row token), not the value itself.

---

## Which logging primitive to use

```text
Writing a log?
  └─ Is it a true bug (should never happen)? → Invariant
  └─ Could it fire repeatedly in a high-traffic path? → SlowLogger
  └─ Otherwise → Logger
       └─ error: something actually failed
          warn: unexpected but recoverable
          info: important lifecycle event (use sparingly)
          debug: verbose diagnostic (almost never enabled — avoid defaulting to this)
```

---

## Common mistakes to flag and fix

| Mistake                                               | Fix                                                 |
| ----------------------------------------------------- | --------------------------------------------------- |
| `import org.slf4j.LoggerFactory`                      | Replace with `Logger.getLogger(ProductArea.X)`      |
| `import mu.KotlinLogging`                             | Same as above                                       |
| `import io.github.oshai.kotlinlogging.*`              | Same as above                                       |
| `import org.apache.logging.log4j.*`                   | Same as above; never add a log4j dependency         |
| `import ch.qos.logback.*`                             | Same as above; tune levels in `logback.xml` instead |
| `logger.info("Foo: $bar")` (interpolation in message) | Move `bar` to metadata map                          |
| `logger.warn(e) { "Constant message" }`               | Use the plain `String` / `Map` overload             |
| `mapOf("error" to …)` or other raw ad-hoc keys        | Use `CustomLogDetails.metadata(...)`                |
| `logger.info(...)` inside every request/event         | Question if it's needed; prefer removal or a metric |
| `logger.error(...)` for expected/handled errors       | Downgrade to `warn` or `SlowLogger`                 |
| `SlowLogger` key includes a dynamic ID                | Change key to a static type name                    |
| `Invariant` for a known/expected condition            | Use `SlowLogger` instead                            |
| Logging PII (email, name, payment data)               | Remove entirely                                     |

Detekt's `PreventBannedImports` rejects all of these imports outside
`core/core-logging/core-logging-logback`, the only module that may touch
logback directly.

---

## Third-party library logs

Faire code logs through `Logger`, never through SLF4J, log4j, or logback
directly. Third-party libraries still log through SLF4J (or through log4j-api,
commons-logging, and `java.util.logging`, which are bridged to SLF4J). Every
service has exactly one SLF4J provider, logback, so all of those logs flow
SLF4J → logback → the service's `src/main/resources/logback.xml`, which
includes the shared `faire-logback-base.xml` from `core-logging-logback`. That
base file defines the JSON console appender and the shared logger levels.
CI enforces this setup: each service image has a
`*_slf4j_single_provider_test` that fails when a second SLF4J provider or
log4j-core reaches the runtime classpath, and `LogbackConfigsParseTest` fails
when a service `logback.xml` produces logback warnings or errors.

To silence a noisy third-party logger in one service, add a `<logger>` element
to that service's `logback.xml`, after the `<include>`:

```xml
<configuration>
    <include resource="faire-logback-base.xml"/>

    <logger name="org.apache.pdfbox" level="OFF"/>

    <root level="INFO">
        <appender-ref ref="console"/>
    </root>
</configuration>
```

Add the logger to `faire-logback-base.xml` only when every service should
suppress it. Do not add log4j2 config files or a second SLF4J provider; they
are ignored or fail CI.
