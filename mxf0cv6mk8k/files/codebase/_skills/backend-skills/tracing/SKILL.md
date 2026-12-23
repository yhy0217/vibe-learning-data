---
name: tracing
description: >
  Opinionated guide for adding distributed tracing to Faire backend code. Use this skill whenever
  you are adding a span, using @Trace or Tracer, reviewing tracing code, writing span tags, or
  deciding whether a method is worth tracing. Also use when someone asks about APM, Datadog spans,
  trace sampling, or span tag conventions. Trigger even if the user just asks "should I add a span
  here?" or "how do I trace this?"
paths:
  - core/core-logging/src/main/kotlin/com/faire/core/tracing/**
  - core/core-observability/src/main/kotlin/com/faire/core/observability/traces/**
  - "**/*Tracer*.kt"
  - "**/tracing/**/*.kt"
metadata:
  id: 0551613f-ab90-4e3d-a995-13c222904668
  version: 2
  product_area: OBSERVABILITY
---

# Tracing

Faire uses Datadog APM on top of OpenTracing. Spans flow from service entry points through
the call graph and are visualized in Datadog.

## Entry points are already traced

You do **not** need to add tracing to service entry points. The infrastructure handles this:

- **HTTP requests** — traced automatically by Datadog's servlet instrumentation
- **Jobs and tasks** — traced by the job/task framework
- **Events** — traced by `EventBusTracer` on publish and consume
- **Database transactions** — traced by `TransactionTracer`
- **Cache operations** — traced by cache implementations (for example, `RedisOnlyCache` and `DistributedRedisBackedCache`)

Adding a span at these boundaries is redundant.

## Should you add a span?

Spans are not free. They consume memory, bandwidth to the Datadog agent, and storage. The
cheapest span is one we never record.

Before adding a span, ask: **"If this span shows up slow or failed in Datadog, does it tell me
something I couldn't learn from the parent span alone?"**

**Worth tracing:**

- Calls to external services or APIs
- Fan-out operations (calling multiple services in parallel or sequence)
- Complex multi-step business logic where timing per-step matters
- Operations that are historically slow or frequently break

**Not worth tracing:**

- Small utility functions (string formatting, simple transformations)
- Pure in-memory computation with no I/O
- One-liner wrappers around already-traced calls

## Adding context to an existing span

Often you don't need a new span at all — you just want to attach a tag to the span that's
already active (e.g. the HTTP request span). Use `tracer.activeSpan()`:

```kotlin
tracer.activeSpan()?.setTag("orders.submit.source", source.name)
tracer.activeSpan()?.setTag("orders.submit.item_count", items.size)
```

This is the right choice when:

- The operation is already covered by a parent span (e.g. you're inside a request handler)
- You want to add a single context value and a new span would be overkill
- You're enriching the trace from a filter, interceptor, or middleware

`activeSpan()` returns `null` if no span is active, so the safe-call `?.` is required.
The tag appears on whichever span is currently open — usually the request or job span.

## How to add a span

### `@Trace` — simple method-level tracing

Use when you want a span for a whole method and don't need to set tags:

```kotlin
import datadog.trace.api.Trace

@Trace
fun fetchInventory(productToken: Token<Product>): InventoryResult {
    // Datadog automatically creates a span named after this method
    return inventoryService.fetch(productToken)
}
```

The span name is derived from the method name. No manual span management needed.

### `Tracer.trace()` — explicit span with tags

Use when you need to set tags, control the operation/resource name, or handle async work:

```kotlin
tracer.trace(
    operation = "inventory.fetch",       // module.action format, max 100 chars
    resource = productToken.value,       // short identifier, not a data dump
) { span ->
    span.setTag("inventory.fetch.source", source.name)
    span.setTag("inventory.fetch.cache_hit", cacheHit)
    inventoryService.fetch(productToken)
}
```

**`Tracer.traceAsync()`** — same, but for `CompletionStage<R>`. The span finishes when the
future completes:

```kotlin
tracer.traceAsync(operation = "inventory.fetch.async") { span ->
    inventoryService.fetchAsync(productToken)
}
```

### Key parameters

| Parameter         | Guidance                                                                                                                                                      |
| ----------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `operation`       | `"module.action"` format. Hard limit: **100 chars** — exceeding this causes Datadog to discard the entire trace, including all metrics.                       |
| `resource`        | A short specific identifier: a token value, an event type, a cache key prefix. Not a serialized object or free-form dump.                                     |
| `parent`          | Defaults to `activeSpan()`. Don't set this manually unless you're tracing across thread boundaries.                                                           |
| `withApmTracking` | Set `true` to generate persistent `trace.<operation>.*` metrics in Datadog even for sampled-out traces. Use for operations you want to monitor in dashboards. |

## Span tags

Tags are how you add context to a span for debugging. They're also stored in trace infrastructure,
so treat them with care.

### Use dots for structure

Dot-separated keys render as a tree in the Datadog trace UI, making them much easier to scan:

```kotlin
// Good
span.setTag("orders.fulfillment.status", status.name)
span.setTag("orders.fulfillment.attempt_count", attemptCount)

// Bad — flat, harder to navigate in Datadog
span.setTag("ordersFulfillmentStatus", status.name)
```

### Keep values small

Tags are stored in trace infrastructure. Don't put large values there:

```kotlin
// Good — a token, an enum, a count
span.setTag("orders.item_count", items.size)
span.setTag("orders.payment_method", paymentMethod.name)
span.setTag("orders.token", orderToken.value)

// Bad — a serialized object, a JSON response body, a full list
span.setTag("orders.response", gson.toJson(response))  // never do this
span.setTag("orders.validation_rules", rules.toString())  // could be huge
```

### No PII in tags

Tags must never contain personally identifiable information:

- No email addresses
- No names or addresses
- No phone numbers
- No payment info (card numbers, bank accounts)
- No government IDs

If you need to correlate a span to a user, use a token (opaque identifier), not a real value.

### Tag setting API

```kotlin
span.setTag("key", value)          // String, Number, or Boolean
span.annotate("key", value)        // Sets tag AND adds to the log MDC context (useful for correlation)
span.setError(throwable)           // Marks span as failed with stack trace
span.setError(reason, throwable)   // Failed with custom message
span.setResource("identifier")     // Override the resource name
span.trackInApm()                  // Enable trace.* metrics for this span
```

Prefer `setTag` for span-only context. Use `annotate` when you also want the value in log lines
emitted during the span's execution.

### Add Datadog facets/measures for filtering

If you add a tag that you'll want to filter or aggregate on in Datadog (e.g. finding all traces
where `orders.item_count > 100`), you need to configure a **facet** (for strings/enums) or
**measure** (for numbers) in the Datadog UI. Do this yourself in Datadog, or file a request with
the Observability team.

## Tracing and sampling

Traces are sampled heavily, with a strong bias toward **errors** and **high latency**. Most
successful, fast traces are dropped and never stored.

Design your spans assuming they will only be seen when something goes wrong or is slow. Tags
that explain _why_ an operation failed or _what_ it was doing are far more valuable than tags
that only make sense in the happy path.

`withApmTracking = true` is the exception: it generates metric aggregations that persist even for
sampled-out traces. Use it for operations you actively monitor.

## Common mistakes

- **Tracing every method** — trace sub-operations that have meaningful cost or failure modes, not every function call
- **PII in tags** — always use opaque tokens to identify users or entities
- **Large tag values** — tags are not a logging sink; put large values in logs, not spans
- **Non-dot tag keys** — `ordersStatus` → `orders.status`
- **Operation name too long** — if it's over 100 chars, the whole trace is silently discarded by Datadog
- **Resource as a data dump** — resource should be a short identifier, not serialized content
- **Overriding `parent` unnecessarily** — the default `activeSpan()` is correct for synchronous in-thread code
