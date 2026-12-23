---
name: maximize-injector-sharing
description: >
  Maximize @ShareInjectorByModule injector reuse across a folder's FaireBackendTestRule
  integration tests or BackendComponentTestRule component tests, and restructure the Bazel
  BUILD.bazel sharding so the reuse actually cuts wall-clock time instead of just reducing
  injector-build counts. Use whenever a user says integration or component tests are slow to
  start, notices the Guice injector is rebuilt for every test class, wants to consolidate
  FaireBackendTestRule.Builder or BackendComponentTestRule.Builder configurations or share test
  infrastructure across a package, or mentions @ShareInjectorByModule, SharedTestFixture, or
  withSharedFixture. For speeding up a single test class rather than a group, use
  `create-component-test` or `test-scenario` instead.
paths:
  - "**/src/integrationTest/**/*.kt"
  - "**/src/componentTest/**/*.kt"
metadata:
  id: e1ece548-ba11-4d82-b63c-9ca4775ec393
  version: 8
  product_area: BACKEND_TEST_INFRA
---

# Maximize Injector Sharing

Reduce redundant Guice injector construction across a folder's `FaireBackendTestRule`
integration tests by generating a consolidated Guice override module via
`@ShareInjectorByModule`, then concentrating those tests into few enough Bazel shards
that the sharing actually happens.

**Component tests (`src/componentTest/`, `BackendComponentTestRule`): read
[`references/component-tests.md`](references/component-tests.md) before Step 1.** That rule's
fingerprint also covers entity roots, classes under test, additional dependencies, and the auto-mock
flag, so unioning modules alone converges almost nothing. The annotation carries four more arguments,
the builder call is `withSharedFixture(...)` instead of `addOverrideModules(...)`, and the sharding
work is usually smaller (most component packages are already one target). Everything below still
applies except where that file says otherwise.

## Why this works, and why it's easy to get only half right

FaireBackendTestRule's includes hundreds of other Guice modules by default, causing each individual
injector creation to be slow. When tests share an injector, the incremental cost of adding a small
module to the shared injector for a single test is very small relative to the high cost of splitting
that test from the others to use its own injector.

`FaireBackendTestRule.Builder.injectorFingerprint()` computes a stable string from every
binding-affecting field plus the resolved module classes. `@ShareInjectorByModule` consolidates
module dependencies across different classes into a unified module, which, when used alone in the
rule builder, produces an _identical_ fingerprint, allowing a single Guice injector, via a
JVM-process-static LRU cache in `TestInjectorFactory`: `MAX_FINGERPRINT_CACHE_ENTRIES = 5`, with
injector teardown on eviction (the fixed `@ShareInjectorGroup` cache holds 2). A shard interleaving
more than five distinct fingerprints will evict and rebuild injectors it already had, so aim for
one fingerprint per target and treat three as the practical maximum.

The trap: **the cache is scoped to one JVM process, and each Bazel test target/shard is its own
JVM process.** Two classes with an identical fingerprint that land in _different_ shards never share
anything — the mechanism can be working perfectly and still produce zero wall-clock benefit if the
matching classes are scattered thin across many shards. Getting a real win requires two separate
things done together: (1) making configs actually identical, and (2) making the Bazel sharding
concentrate those identical configs into the same shard. Doing only the first is a common
half-measure that looks right in code review but may do nothing in CI.

## Deliverable

A PR (or PR stack) that, for one Bazel-package folder of `FaireBackendTestRule` integration tests:

1. Adds @ShareInjectorByModule annotations to each test class, with the Guice module dependencies of
   that class.
2. Modifies each `FaireBackendTestRule.Builder` to override the module name declared in the
   annotation of its containing class.
3. Restructures `BUILD.bazel` so each cluster's members concentrate into as few shards as the
   runtime ceiling allows (Steps 7-9)
4. A before/after benchmark on the whole target(s), not a filtered subset, reported in seconds
5. A `git diff` in which the number and location of `allowLargeQueries()` call sites are unchanged

## Workflow

### Step 0: Scope to one Bazel package, and audit coverage first

Find the `BUILD.bazel` that actually compiles the folder's tests. A subdirectory with its own
`BUILD.bazel` is a separate Bazel package with its own shard pool — injector-cache sharing never
crosses Bazel targets, so treat each such subdirectory as an independent application of this whole
procedure, not part of the parent's, even when the Kotlin package name is a prefix of the one you
started with. One package per invocation.

Before changing anything, run `bazel query 'labels(srcs, //<pkg>:<target>)'` for every generated
shard target and confirm each `*Test.kt` appears in exactly one target. Pre-existing double-runs do
occur — a carve-out target selecting files via `srcs` whose sibling target has no matching
`exclude` — and cost a full extra execution of that class on every CI run. Fixing one is in scope.

**An existing `@ShareInjectorByFingerprint` is not evidence that the package already shares.** Detect
it the same way you verify a conversion — count `Built injector in` lines in `test.log`; if that count
equals the class count, the annotation is a no-op. It only opts a class into the `key=fp:` cache; it
does nothing to make two classes _agree_ on a fingerprint, so a package can carry it on every class
and still build one injector per class, with no warning and no failing check (both
`backend-persistence` packages converted in this batch — `com.faire.retailer`, 5 classes, and
`com.faire.brand`, 4 classes — were in exactly that state, every member declaring a different
entity-root set). Migrating to `@ShareInjectorByModule` is what makes the declarations union into one
shared configuration rather than merely permitting a match that never happens.

### Step 1: Move test rule builder module setup into the annotation

**Component tests (`src/componentTest/`, `BackendComponentTestRule`): read
[`references/component-tests.md`](references/component-tests.md) before starting this step.** That
rule has four more fingerprint inputs and a different builder call, so the instructions below need
that file's deltas to produce a converging cohort.

First, remove any existing `@ShareInjectorGroup` or `@ShareInjectorByFingerprint` annotations from
the classes in scope — `@ShareInjectorByModule` supersedes both, and leaving them in place produces
conflicting fingerprint logic.

For each test class, add @ShareInjectorByModule annotation to the class, with the same module name
across all classes. Extract the full `FaireBackendTestRule.Builder()` chain: every
fingerprint-impacting flag call and every `extraModules(...)` / `addOverrideModules(...)` argument
that this class actually needed. If the current chain is a package-wide helper that already unions
every class's modules, or every class already lists the same set, do not copy that union into each
annotation. Recover each class's own modules from the last commit before the helper, and list only
those. Take the class names of those Guice modules and include them in a @ShareInjectorByModule
annotation. Replace the modules and flags on the builder with one
`.addOverrideModules(NameOfSharedModule)` call, preserving the `.withMySql()` flag — classes that
call it and classes that don't always produce different fingerprints, so never group both under the
same `@ShareInjectorByModule` name — and `.allowLargeQueries()` (fingerprint-neutral, keep
per-class).

**Bad → good:** Do NOT copy a shared union helper's module list onto every class's annotation.
Instead, list only the modules that class passed to the builder before the helper existed; let KSP
union them.

For this step, we always attempt to use a single module name across all tests, to consolidate to a
single injector fingerprint. Splitting across multiple injectors is not performed at this stage, but
only in step 3, and when absolutely necessary. Remember our goal is to minimize the number of
injector creations necessary across all tests.

DO NOT include the module dependencies of other tests - let the KSP preprocessor handle consolidation
of dependencies for tests that share a module of the same name. Only include the dependencies of the
current test class in its annotation.

A module that is already a named class with an accessible zero-arg constructor can be named directly
in the annotation — `FooModule::class` — including one that lives in another Bazel target. Do not
wrap such a class in an `object` just to list it; the generated module instantiates it once, at one
call site, so it needs no `object` to make its bindings deterministic.

For anonymous modules defined for the builder, and parameterized module constructors, extract these
into named `object`s, each in its own file — this codifies one specific instantiation for static
reference in the annotation; the original parameterized module class is untouched and still usable
elsewhere. Consolidate into one object only when every class needing it passes identical constructor
arguments — don't create redundant modules for the same values. If two classes need different
argument values, that's a different configuration: give each its own named object and its own
`@ShareInjectorByModule` group rather than hardcoding one class's value onto the other. Include these
singleton modules in the annotation.

For flags such as `.withRealEmailSender()`, include a module class in the annotation that performs
the same function — for instance, `TestRealEmailSenderModule`, which performs an equivalent binder
override. Search for an existing one first (e.g. `grep -rl "TestRealEmailSenderModule"
--include="*.kt" .`) before assuming you need to create it. If no corresponding override module
exists yet, keep the flag on the builder for now and note the blocker in the PR description — a
class with one unshared flag still shares with classes that have the same flag, so partial sharing
beats none. Keeping a flag is not layering: builder flags are fingerprint inputs but are not modules,
so the "do not layer extra modules on top of the shared module" rule below applies to
`.addOverrideModules()` / `.extraModules()` only. If you want to eliminate the flag entirely,
create the module in the `testFixtures` source set of the Bazel package that owns the feature being
overridden — not the calling test's package — but only if that cross-package dependency is already
present or trivially addable. If unsure which package owns the feature, run
`bazel query 'attr(srcs, "ProductionClassName.kt", //...)'` to find the target that defines the
production class, then use that target's package.

**Do not layer extra modules on top of the shared module in the builder.** A class that layers
anything produces a unique fingerprint and therefore shares with nobody, so the layering is pure
risk with no upside. Add additional modules via the annotation only.

On `BackendComponentTestRule`, `withEntities`/`withClassUnderTest`/`withAdditionalDependencies` and
the `mockTransitiveCollaborators` flag are fingerprint inputs too, so they move into the annotation's
`entities` / `classesUnderTest` / `additionalDependencies` / `mockTransitiveCollaborators` arguments
and the class calls `withSharedFixture(<GeneratedName>)` —
[`references/component-tests.md`](references/component-tests.md) has the field map, the
`mockTransitiveCollaborators` must-agree rule, and the promotion recipe for anonymous or
factory-built modules.

**Anonymous or factory-built modules block sharing silently: read
[`references/hoisting-modules.md`](references/hoisting-modules.md) before converting a class whose
builder passes one.** A module that fails `StatelessModuleValidator.isProvablyStateless` nulls the
fingerprint, so the class shares with nobody; that file has the detection commands, the hoisting
transform, and the two shapes that must not be hoisted.

### Step 2: Add flag to Bazel test target

Add `share_injector_modules = True,` to the Bazel test target definition, so that tests compile with
a KSP plugin to construct the shared module(s). The component-test macros
(`kt_jvm_backend_h2_component_test_faire`, `kt_jvm_backend_mysql_component_test_faire`) forward it
too; those targets also need
`//core/core-test-infrastructure/core-test-infrastructure-api/src/main/kotlin:core_test_infrastructure_api`
on `deps` for the annotation.

### Step 3: Test the unified module

> ⚠️ **Hard rule:** If consolidation causes a test failure, the only fix is to split the shared
> module into a smaller group. Never weaken an assertion, add `@Suppress`, delete a test, or mark
> one flaky/disabled — those hide a real regression the union introduced.

Ideally, all tests will be able to share the same injector signature, but some tests may be
incompatible with the dependencies of other tests. Run the tests. If all pass, continue. If any
fail, bisect as follows: read the assertion diff first — it names the value that changed. Check
whether a newly-unified module is a `*WorkerModule` (highest risk, see below) or
`TestRealEmailSenderModule`; if so, pull that module out of the shared annotation first and re-run
only the failing class (`bazel test //<pkg>:<target> --test_filter=FailingClassName`). Otherwise,
bisect by removing half the newly-unified modules from the annotation and re-running only the
failing class the same way, narrowing until removing one specific module makes it pass — that
module defines the split boundary. Give the tests that depend on the isolated module their own
`@ShareInjectorByModule` name and repeat Step 1 for those classes. If more than three modules each
independently cause failures, stop bisecting further and give each its own group instead. Repeat
until all tests pass.

DO NOT split modules based on assumptions or risk that it might fail, only actual failures proven
by test execution should be justification for making a split.

**`*WorkerModule`s are the highest-risk union members.** They register entity listeners and
recalculation paths that mutate data or change generated output, and the failure surfaces as an
assertion seeing a _different value_, not as an exception. Two measured cases:
`BackendOrdersTaxesWorkerModule` changed invoice PDF copy from "Import fees… $0.00 duties" to
"VAT & import fees… $32.50 VAT" (#283912), and `BackendOrdersBusinessIdentifierWorkerModule`
recalculated VAT onto an already-shipped order, breaking an assertion of empty chargeable tax items
(#283913). "It compiled and nothing crashed" is not validation.

`withRealEmailSender()`/`TestRealEmailSenderModule` has also been observed to occasionally alter
validated behaviour, but more often than not has little impact on test assertions.

### Step 4: Benchmark honestly

Run the whole target(s) before and after with `--nocache_test_results` and compare per-shard
durations — never a filtered subset, which can hide a real win or manufacture a fake one. One pass
that merged 9 configs but left the 5-shard split untouched cut injector builds 15 → 11 while making
total duration _worse_ (615.3s → 699.5s); concentrating the same tests per Step 5 flipped the
full-package comparison to 1619.9s → 1231.7s. The concentration is what pays.

Record both numbers: **critical path** (max single shard — what wall-clock waits on, since shards run
in parallel) and **total compute** (sum of all shards — what CI pays for).

The determining field is `auto_expand`, not `auto_expand_groups`. If `auto_expand = False` (the
macro default when the parameter is omitted), the target compiles as one single-JVM target — use
the "after" measurement from this step (post Step 1-3 consolidation): if it is under 240 seconds,
stop here, no further balancing is required. If `auto_expand = True`, the target is already
sharded — either into `auto_expand_groups` shards if that's set, or into one shard per `*Test.kt`
file (the legacy per-file mode) if left unset, which is the most-sharded state, not the least —
continue to Step 5 regardless of runtime.

### Step 5: Restructure Bazel sharding so generated modules and test scenarios concentrate, not scatter

`auto_expand_groups` in `kt_jvm_backend_integration_test_faire` / `kt_jvm_test_faire` sorts
`*Test.kt` files alphabetically and assigns them round-robin across N shard targets, so a generated module's
usingtests land wherever the alphabet puts them — usually thin across every shard. If the current shard
count spreads a module thin, split the single target into separate targets, one per generated module (or group
of related modules), each sized so that a module's using tests land together.

Likewise, a common test scenario shared between two classes in the same shard only needs to be constructed
once, but if those two classes are split into separate shards, that test scenario must be built twice,
once in each shard. Split common test scenario users into their own targets.

Define the partition with **one** canonical list of the special-case or flagged tests (`_SPECIAL_TESTS`
below) — the group most likely to need manual curation, not the bulk remainder. Use it as `exclude`
on the bulk/common target, so new files default into the common group, and as `srcs` on the special
target. One list, two roles: that is not duplication. Never maintain two (or more) _independent_
hardcoded lists: they drift, and a file added later ends up in both targets or neither.

```python
_SPECIAL_TESTS = [
    "SomeFlaggedTest.kt",
]

kt_jvm_backend_integration_test_faire(
    name = "..._common",
    srcs = glob(["*Test.kt"]),
    exclude = _SPECIAL_TESTS,
    share_injector_modules = True,
    ...
)

kt_jvm_backend_integration_test_faire(
    name = "..._special",
    srcs = _SPECIAL_TESTS,
    select_classes_from_srcs = True,  # --select-package would over-match
    share_injector_modules = True,
    # If this target holds only one logical group, use auto_expand = False here —
    # never auto_expand_groups = 1 (see Step 6).
    ...
)
```

For component-test packages, the partition that matters is usually H2 vs MySQL rather than shard
count: most are already `auto_expand = False`, and one `withMySql()` class both diverges the cohort
and forces a MySQL sidecar onto the whole target. See
[`references/component-tests.md`](references/component-tests.md) → **Bazel changes**.

### Step 6: Rebalance shard count against 240s / 300s

Every target must clear **300s** — developers block on this signal, so it is a hard ceiling, not a
goal. Aim for **240s** to absorb CI and remote-executor variance a single local run won't show.
Report measured seconds against both numbers. Concretely: under 240s needs no action; 240-300s,
attempt a reshard (recommended but not mandatory); at or above 300s, resharding is mandatory.

Measure actual per-shard wall-clock; don't estimate from test counts. A single slow outlier can blow
the ceiling even in a small shard.

- Any shard at or above 240s: try `auto_expand_groups + 1` on that target and re-measure. **This is
  not monotonic** — `auto_expand_groups` re-deals every file alphabetically, so +1 can group two slow
  classes together and lose on both axes. #283896 went 4 → 5 shards and got worse (worst shard
  287.8s → 311.2s, total compute 862s → 1023s), and reverted. Budget roughly +35s of total compute
  per added shard.
- Every shard well under half the ceiling: try `auto_expand_groups - 1`. Each shard pays a fixed
  startup cost (sidecar spin-up, DB migrations, JVM warmup — 20-30s observed) independent of test
  count, and fewer/larger shards concentrate bucket members further. Don't split further than the
  ceiling requires. **Never decrement to `auto_expand_groups = 1`** — that keeps paying the
  `auto_expand` round-robin machinery for a target that is really unsharded; switch to
  `auto_expand = False` instead and drop `auto_expand_groups` entirely.

Stop when every target holds one fingerprint and the remaining time is test-body execution: sharing
is then exhausted, and further latency needs `create-component-test`, `test-scenario`, or isolating
the outlier class. Say so in the PR, name the classes that dominate, and stop splitting — #283896 landed at
287.8s for exactly this reason, with total compute improved.

### Step 7: Document work

If any module splits were performed in step 3, justify them by citing the test failures in the PR
description. An unjustified split is a failure to complete the objectives of the skill.

Include a summary in the PR description of relevant performance metrics from before and after your
changes - number of shards/targets, individual shard execution times, critical path time, and total
test footprint of the affected targets.

## Core Principles

1. **The cache is per-shard-JVM, not per-repo.** Sharing without shard concentration is invisible in
   CI, and an annotation elsewhere in the codebase doesn't mean "already shared" — check co-location.
2. **Suppressions never widen.** `allowLargeQueries()` disables `LargeQueryThrowingInterceptor`,
   whose job is to fail a test whose query is large enough to pin an RDS-proxy connection in
   production; the builder method is `@Deprecated` precisely because it grandfathers known queries.
   It is deliberately excluded from the fingerprint, so hoisting it into a shared extension is
   invisible to every check in this skill while silently disabling the guard for the whole cohort.
   Keep it per-class and lose nothing: fingerprint-neutrality means the class still shares the
   cohort's injector, and `setUp()` rewrites the interceptor from each class's own builder before
   every test method. Same reasoning for any flag that turns a check off instead of swapping an
   implementation.
3. **Benchmark the whole target, both ways, in seconds.** A number you didn't measure is not a
   result, and a target-level constraint (`sidecars`) is not satisfied by a per-class fingerprint.
