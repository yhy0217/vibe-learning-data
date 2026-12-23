---
name: producers
description: >
  Use this when understanding, analyzing, explaining, creating, modifying, or testing code that leverages the Producers framework 
  (a DAG-based parallel computation). 
  ALWAYS use this skill when creating new Producer classes, adding @Dependency annotations, creating @Qualifier 
  annotations, modifying @Produces methods, writing Producer class tests, or modifying code that imports from com.faire.producers.api.
paths:
  - "**/*Producer.kt"
  - "**/*ProducerGraph.kt"
  - "**/*ProducerTest.kt"
  - "**/producers/**"
  - core/core-producers/**
metadata:
  id: 4b2db2fa-4c65-45e4-91da-5ba6f22ac29d
  version: 4
  product_area: PRODUCERS
---

Producers is Faire's DAG-based computation framework. A producer graph declares typed nodes
and their dependencies; the runtime resolves the DAG, executes nodes in parallel where possible,
and returns the final result.

## Database transactions

**Never call a producer graph from inside an open database transaction.** That includes any code path where a DB session/transaction is active around the graph invocation (for example, inside `transactor.callPrimary { }` or similar session-scoped transactional helpers).

Producer graphs may execute work on multiple threads, but database sessions and transactions (including Hibernate sessions) are thread-bound and must not be shared across those threads. Read or persist what you need inside a short transaction, then invoke `graph.produces(...)` with the inputs you already have; or, when the flow allows, run the graph before opening a transaction.

## Core Concepts

| Concept                | Description                                                                                                                               |
| ---------------------- | ----------------------------------------------------------------------------------------------------------------------------------------- |
| **Producer**           | Marker interface (`Producer`). All concrete producers, graphs, and composites implement it.                                               |
| **ProducerGraph**      | `@ProducerGraph` on an interface — the top-level entry point that wires nodes into a DAG.                                                 |
| **Concrete Producer**  | A `@Singleton` class implementing `Producer` with a `@Produces` method containing business logic.                                         |
| **Composite Producer** | An interface (without `@ProducerGraph`) or class with `@Dependency` annotations — groups related producers for reuse across graphs.       |
| **Qualifier**          | A `@Qualifier` annotation to disambiguate when two producers output the same type.                                                        |
| **Runtime input**      | A parameter on the graph's `@Produces` method that is not produced by any node — becomes a caller-supplied argument.                      |
| **Produced input**     | A parameter on a concrete producer's `@Produces` method whose type matches another producer's output — resolved automatically by the DAG. |

## Project Setup

To use Producers in a package, add the producers KSP processor and the `core_producers` dependency
to its `kt_jvm_library_with_faire_plugins` target in `BUILD.bazel`:

```python
kt_jvm_library_with_faire_plugins(
    name = "my_module",
    extra_plugins = ["//bazel/kotlin:producers_processor"],
    deps = [
        "//core/core-producers/src/main/kotlin:core_producers",
        # other deps
    ],
)
```

The processor also creates a sibling `<name>_producer_graphs` target that CI uses to publish
graphs. After adding it, run code generation to verify by compiling with
`bazel build //my-project/...` (KSP runs automatically as part of the Bazel Kotlin compile).

## Adding a Producer

Producer classes should be added to relevant packages and optionally maybe be group into a producers package (e.g., `com.faire.carts.producers`).

```kotlin
@Singleton
internal class MyProducer @Inject constructor(
    private val myService: MyService,
) : Producer {
    @Produces
    fun produces(inputFromOtherNode: SomeType): MyOutput {
        return myService.compute(inputFromOtherNode)
    }
}
```

- The `@Produces` method parameters are resolved from other producers or graph inputs.
- The return type becomes available to downstream nodes.
- Use `@Singleton` and `@Inject constructor` for Guice wiring of non-producer dependencies.

## Adding a Graph

A graph is an interface that wires producers into a DAG. Creating one requires three pieces:
the graph interface, an executor qualifier, and Guice wiring.

### 1. Define the executor qualifier

Every graph needs an executor service bound. It's bound using a qualifier annotation:

```kotlin
@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class MyGraphExecutor
```

### 2. Define the graph interface

```kotlin
@TagProductArea(ProductArea.MY_AREA)
@ProducerGraph
@MyGraphExecutor
@Dependency(ProducerA::class)
@Dependency(ProducerB::class)
@Dependency(ProducerC::class, MyQualifier::class)  // qualifier when type conflicts
internal interface MyProducerGraph : Producer {
    @Produces
    fun produces(runtimeInput: RequestType): FinalOutputType
}
```

- `@Dependency` entries declare every producer in the graph (or use composites).
- Parameters on `@Produces` that are not produced by any node become runtime inputs.
- The return type must match the output of exactly one declared producer.
- Dependencies on concrete producers with their own `@Dependency` annotations are pulled in transitively.

### 3. Run code generation

KSP generates the graph implementation of the interface (e.g., `MyProducerGraphImplementation`).
Compile with `bazel build //my-project/...` (KSP runs automatically as part of the Bazel Kotlin compile).

### 4. Wire the executor in Guice

In your app module, provide the executor.

- Virtual threads executors are recommended for most i/o bound graphs.
- Ask the user to confirm what executor service to use.

```kotlin
@Provides
@Singleton
@MyGraphExecutor
fun provideMyGraphExecutor(faireExecutors: FaireExecutors): ExecutorService {
    return faireExecutors.newVirtualThreadPerTaskExecutor("my-graph-executor")
}
```

Bind the graph to the generated implementation:

```kotlin
bind<MyProducerGraph>().to<MyProducerGraphImplementation>()
```

### 5. Use the graph

Inject the graph and call `produces()`:

```kotlin
@Singleton
internal class SomeService @Inject constructor(
    private val myGraph: MyProducerGraph,
) {
    fun someServiceFunction(...): ... {
        // some logic
        val graphOutput = myGraph.produces(runtimeInput)
        // some more logic
        return someResult
    }
}
```

Do not call `myGraph.produces(...)` from inside a transactional session callback; see [Database transactions](#database-transactions).

## Composite Producers

Composites group related producers into a reusable sub-graph. They are interfaces (without
`@ProducerGraph`) or classes with `@Dependency` annotations:

```kotlin
@Dependency(SubProducerA::class)
@Dependency(SubProducerB::class, SomeQualifier::class)
@Dependency(SubProducerC::class)
internal interface MyCompositeProducer : Producer {
    @Produces
    fun produces(runtimeInput: InputType): CompositeOutputType
}
```

or

```kotlin
@Singleton
// any number of dependencies
@Dependency(SubProducerB::class)
internal class ProducerA @Inject constructor(
) : Producer {
    @Produces
    fun produces(someRuntimeInput: InputType, inputFromB: SomeType): SomeOtherType {
        // Implementation
    }
}
```

Then reference the composite in a graph or another composite:

```kotlin
@ProducerGraph
@Dependency(MyCompositeProducer::class)
@Dependency(ProducerA::class)
@Dependency(FinalProducer::class)
internal interface MyProducerGraph : Producer { ... }
```

Composites support arbitrary nesting.

A composite is compile-time packaging only. KSP generates an implementation for `@ProducerGraph`
alone, so a composite cannot be injected or run, including in a test. When a sub-graph is worth
testing on its own, declare it as a nested `@ProducerGraph` with an executor qualifier and
`@TagProductArea`, then reference it with `@Dependency` from the parent. The parent flattens either
kind into its own DAG, so this does not change how the parent executes. Never inject a
`*ProducerGraph` into a producer and call it from `@Produces` — that hides those nodes from the
parent DAG, so they cannot be scheduled or deduplicated with the rest of the graph.

## Qualifier Annotations

When two producers in the same graph output the same type, use a qualifier to disambiguate.

Place qualifiers in a `qualifiers/` subdirectory:

```kotlin
// producers/qualifiers/MyQualifier.kt
package com.faire.mymodule.producers.qualifiers

import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class MyQualifier
```

Usage on `@Dependency`:

```kotlin
@Dependency(ProducerA::class, MyQualifier::class)
```

Usage on a consumer's `@Produces` parameter:

```kotlin
@Produces
fun produces(@MyQualifier valueFromA: SomeType): Output { ... }
```

## Well-Scoped Producers

| Do                                                        | Don't                                                                  |
| --------------------------------------------------------- | ---------------------------------------------------------------------- |
| One `@Produces` method per producer                       | Multiple produces methods are not supported                            |
| Reuse producers/composites across graphs                  | Duplicate logic in multiple producers                                  |
| Keep producer scope small and focused                     | Large, complex producers                                               |
| Single output type per graph                              | Multiple output types per graph are not supported                      |
| Run `graph.produces(...)` outside any open DB transaction | Invoke a producer graph inside a session/transaction callback          |
| Reference a sub-graph with `@Dependency` so it flattens   | Inject a `*ProducerGraph` into a producer and call it from `@Produces` |

## Batching

Use `@Batched` to parallelize a producer over a collection input:

```kotlin
@Singleton
internal class BatchedProcessor @Inject constructor() : Producer {
    @Produces
    fun produces(@Batched(5) items: List<Item>): List<Result> {
        // Called N times with chunks of up to 5 items each.
        // Results are aggregated automatically.
        return items.map { process(it) }
    }
}
```

- Annotate **at most one** parameter.
- The parameter must be `List<*>`, `Set<*>`, or `Map<*, *>`.
- The return type must also be a collection of the same kinds.
- Batch count = `ceil(collection.size / batchSize)`.

## `@RunOnRequestThread`

```kotlin
@RunOnRequestThread
@Singleton
internal class TypeAdapterProducer @Inject constructor() : Producer {
    @Produces
    fun produces(input: A): B = input.toB()
}
```

- Runs on the calling thread instead of the executor pool.
- **Only** use for trivial adapters (type conversions, field extraction) with zero I/O.
- Blocks submission of further tasks — misuse causes graph-wide performance regressions.

## Error Handling

- **Default propagation**: An exception in any producer propagates to the graph caller.
  Downstream nodes that depend on the failed node are not executed.
- **Timeouts**: Override `val timeout: Duration?` on a `Producer` to set per-node or per-graph timeouts.
  - `ProducerNodeTimeoutException` — individual node exceeded its timeout.
  - `ProducerGraphTimeoutException` — entire graph exceeded its timeout.
- **`Result<T>`**: When Producers define an input parameter of type `kotlin.Result<T>`, failures/timeouts of the upstream Producer of `T` are wrapped rather than propagated,
  allowing the downstream consumer(s) to handle errors explicitly and prevent the failure/timeout from propagating further.

## Testing Best Practices

For test mechanics — picking unit vs component vs integration, test rules, module wiring, seeders — follow the
`kotlin-testing` and `create-component-test` skills; they are the source of truth.
Full guidance lives in
[Testing Producers](https://www.notion.so/faire/Testing-Producers-1352efb5c25a80efae9fdb343bb385b5).

What is specific to producers:

- **Unit and component tests own the nodes; graph integration tests own the edges.** A producer's own logic and
  edge cases go in `src/test` (direct instantiation) when it has no injected dependencies, or `src/componentTest`
  when it needs DI.
- **A graph integration test exists to cover the contracts between producers** — the assumptions a consumer makes
  about its upstream's output (keyed a certain way, pre-filtered, disjoint, already permission-checked). Only add
  one where a producer's output is genuinely another producer's input. A producer that just maps a value into a
  response field is already covered by the endpoint's happy-path integration test.
- **Use real implementations for every producer in the chain under test.** Fake only at the graph's boundary
  (vendor clients, clock, external I/O); a fake inside the chain erases the edge being tested. DB seeders are
  encouraged: realistic state is the goal, realistic business logic is the requirement.
- **Design stronger contracts.** Use strong types, data structures and data flow such that assumptions and
  implicit contracts are avoided/reduced. Use defensive techniques to ensure producers validate their input
  requirements.
- **A nested `@ProducerGraph` is a test seam; a plain composite is not.** Prefer it when a sub-chain is worth
  testing on its own. See Composite Producers above.

## Key Source References

| What                      | Path                                                                                |
| ------------------------- | ----------------------------------------------------------------------------------- |
| Framework API             | `core/core-producers/src/main/kotlin/com/faire/producers/api/`                      |
| `Producer` interface      | `core/core-producers/src/main/kotlin/com/faire/producers/api/Producer.kt`           |
| `@ProducerGraph`          | `core/core-producers/src/main/kotlin/com/faire/producers/api/ProducerGraph.kt`      |
| `@Dependency`             | `core/core-producers/src/main/kotlin/com/faire/producers/api/Dependency.kt`         |
| `@Produces`               | `core/core-producers/src/main/kotlin/com/faire/producers/api/Produces.kt`           |
| `@Batched`                | `core/core-producers/src/main/kotlin/com/faire/producers/api/Batched.kt`            |
| `@RunOnRequestThread`     | `core/core-producers/src/main/kotlin/com/faire/producers/api/RunOnRequestThread.kt` |
| Example graph             | `carts/src/main/kotlin/com/faire/carts/producers/CartFetcherProducerGraph.kt`       |
| Example composite         | `carts/src/main/kotlin/com/faire/carts/producers/CompositeBrandCartsProducer.kt`    |
| Example qualifiers        | `carts/src/main/kotlin/com/faire/carts/producers/qualifiers/`                       |
| Example unit tests        | `carts/src/test/kotlin/com/faire/carts/producers/`                                  |
| Example component tests   | `carts/src/componentTest/kotlin/com/faire/carts/producers/`                         |
| Example integration tests | `carts/src/integrationTest/kotlin/com/faire/carts/producers/`                       |
| Guice wiring (prod)       | `carts/src/main/kotlin/com/faire/carts/CartsAppModule.kt` (line 74)                 |
| Guice wiring (test)       | `carts/src/integrationTest/kotlin/com/faire/carts/TestCartsAppModule.kt` (line 161) |

## Checklist: Adding a Producer to an Existing Graph

1. Create the concrete producer class (`@Singleton`, `@Inject constructor`, implements `Producer`)
2. Implement the `@Produces` method — parameters match outputs of other producers or graph inputs
3. Add a qualifier annotation in `qualifiers/` if the output type conflicts with another producer
4. Add `@Dependency(MyNewProducer::class)` (with qualifier if needed) to the graph or composite interface
5. Run KSP code generation by compiling with `bazel build //my-project/...` (KSP runs
   automatically as part of the Bazel Kotlin compile)
6. Write tests — cover the new producer's logic, and check whether the edge it adds carries a contract
7. Run tests and lint: `bazel test //my-project/...` (see run-bazel)
