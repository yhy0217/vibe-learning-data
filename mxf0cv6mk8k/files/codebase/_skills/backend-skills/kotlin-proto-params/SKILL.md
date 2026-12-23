---
name: kotlin-proto-params
description: >
  Use when writing or reviewing Kotlin code that constructs a Wire proto message (e.g., `MyProto(...)`),
  calls `.copy()` on a proto, or uses `.newBuilder()` / `.Builder()` on a proto.
  Wire proto classes extend `Message`. Enforces named parameters on all constructor and `.copy()` calls,
  and prohibits builder patterns (with one narrow search-response exception).
paths:
  - "**"
metadata:
  id: b4dd530a-0569-4f0f-9013-09026b237615
  version: 3
  product_area: INFRA
---

Wire proto field order can change between versions, so a positional argument can silently bind to
the wrong field. Builders add noise; a named-parameter constructor or `.copy()` is cleaner
(`styleguide/kotlin/protos.md`). Hence the two rules below.

## Identifying Wire Proto Classes

Wire-generated proto classes extend `com.squareup.wire.Message`. If you see a class that extends
`Message`, any construction or `.copy()` call on it must follow these rules.

**Note:** gRPC-generated Java classes (which do NOT extend `Message`) may use `.newBuilder()`
legitimately — this skill applies **only** to Wire protos.

## Rule 1: Always Use Named Parameters

When constructing or copying proto instances, **always use named parameters** for every argument.
This applies even when only a single field is being set, and even in `.copy()` calls, because the
field order can change.

See `references/examples.md` for correct and incorrect code examples.

See `styleguide/kotlin/protos.md` §"Creating Proto Instances" for the authoritative reference.

## Rule 2: Don't Use `.newBuilder()` / `.Builder()`

Don't use `.newBuilder()` or `.Builder()` on Wire proto messages:

- For **new instances**: use the named-parameter constructor
- For **modifications**: use `.copy()` with named parameters

See `references/examples.md` for examples.

### Narrow Exception: Search Response Builders

Per `styleguide/kotlin/protos.md`, there is exactly **one** accepted exception: **search response
classes** in the `search/` module assembled incrementally across many steps, where each intermediate
`.copy()` would allocate a new object and the cumulative memory cost is a real concern.

This exception applies **only** when ALL of the following are true:

1. The class is a **search response** proto (not a request, not an internal model)
2. The object is being **incrementally assembled** across multiple steps/calls
3. The code lives in the **`search/` module**

If any condition is not met — use named-param constructors or `.copy()`.

## Anti-Patterns to Avoid

1. **Positional arguments** — Never pass proto constructor args without names
2. **Positional `.copy()` args** — Named params required in `.copy()` too
3. **Builder pattern** — `.newBuilder()` / `.Builder()` outside the search exception above
4. **Skipping named params for "obvious" fields** — Token fields, booleans, and single-field constructors still require named parameters
5. **Misapplying the search exception** — "We have memory concerns too" is not sufficient; the exception is only for search response incremental assembly in the `search/` module
