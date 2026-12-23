---
name: reduce-test-reruns
description: >
  Lower a folder's unit and component test reruns using //tools/test_impact_viz: split Bazel
  targets, narrow deps, and add interfaces, one stacked PR per change. Use when asked to reduce
  test reruns.
argument-hint: "<folder> [min-savings=3%] [max-changes=5]"
metadata:
  product_area: BAZEL
  id: e9982584-691b-4c76-b3ac-328705621bc2
  version: 2
---

# Reduce Test Reruns

A test target re-runs whenever anything in its transitive Bazel deps changes. The goal is for each
unit and component test target to depend only on the code it exercises, so that editing an
unrelated file under the folder re-runs nothing. Success is measured with one number: the
visualizer's **total reruns** for the folder, per test type.

Scope is **unit and component** tests. Integration tests appear in the report but are out of scope
unless the user asks: they boot the app and legitimately depend on most of it.

## Arguments

Parse `$ARGUMENTS`:

- **folder** (required): the directory or `//package` to optimize, e.g. `retailers/retailers-insider`.
  If missing, ask for it.
- **min-savings** (optional, default `3%`): the smallest saving a change may have to be kept.
  It is checked **per test type**, never on unit and component combined: a change qualifies when
  unit reruns or component reruns drop by at least this share of that type's own total just before
  the change, and the other type does not go up. For example, component `66 -> 60` is 9% and
  qualifies even though unit dominates the combined total. Accept `min-savings=3%`,
  `min-savings 3`, or plain wording such as "at least 3% per change".
- **max-changes** (optional, default `5`): the most changes to keep in this run, counted as PRs on
  the stack, or as commits on the single branch when `gh stack` is unavailable. Accept
  `max-changes=3`, or wording such as "make 3 changes". Only kept changes count; reverted attempts do
  not. Enabling per-file splits count too.

State the values you are using before Step 1, including the defaults.

## Deliverable

A stack of small PRs (via the `gh-stack` skill), each making **one** structural change,
each with a `### Why` body that names the files involved, says what they made tests reach, and ends
with the measured change for **both** unit and component tests, even when one did not move:

```text
test_impact_viz total reruns for retailers/retailers-insider:
unit 895 -> 841 (-6.0%), component 66 -> 66 (+0.0%).
```

Take both numbers from the `--baseline` run in Step 4, and put the same lines in the commit message.

If `gh stack` is unavailable, do not stop after the first
PR: put each change in its own commit on one branch, each commit message carrying its delta lines,
and open a single PR whose body lists every commit's delta.

Every PR compiles, keeps its tests green, keeps detekt coverage complete, lowers total reruns for at
least one in-scope type by at least **min-savings**, and raises no other type. The one exception is
an enabling per-file split (see Common optimizations).

## Step 1: Measure the baseline

Write reports to the scratchpad, not the repo.

```bash
bazel run //tools/test_impact_viz -- <folder> --out <scratch>/impact.html --json-out <scratch>/before.json --top 10
```

`tools/test_impact_viz/README.md` defines how total reruns is counted. Compare it only before/after
for the same folder, and ignore "Filled %". Start from the top test targets that `--top` prints: one with
many methods that reaches many big source targets is where one change pays most. Offer the user the
HTML report for a visual check.

## Common optimizations

Some kinds of package hold files that are almost always independent of each other: each file is a
leaf that its siblings never import. Bundling them into one target means a test of one of them
re-runs whenever any sibling changes, and so does every consumer that needs only one of them. Check
the folder for these first; they are usually the cheapest large wins.

The general signal is any target whose consumers each use one or two of its files. The kinds below
nearly always qualify:

| Package holds                                                                                       | Why it's independent                                                                     |
| --------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------- |
| Endpoints (`*Api`, `*Action`)                                                                       | Each is a separate route; siblings never call each other                                 |
| Tasks                                                                                               | Each is a separate scheduled or admin entry point                                        |
| Jobs                                                                                                | Job definitions are payload plus enqueue metadata; callers enqueue one or two, never all |
| Job handlers                                                                                        | Each handles one job type; they share collaborators, not each other                      |
| Data providers (Redis-backed caches, `RedisOnlyCache` providers, Dynamo `DynamoBackedDataProvider`) | Each wraps one key space or table; consumers read one or two                             |
| Persistence entities, queries, caches and models                                                    | Each maps one table or key; consumers touch a few                                        |
| Api/contract packages (interfaces, DTOs, constants, protocol, job definitions)                      | Consumers import one or two symbols; the rest only widen their reach                     |
| Small logic, core or helper packages                                                                | Pure classes with no dependency on their siblings                                        |

For these, go past Remedy A and give **each file its own `kt_jvm_library`**:

- Name each target `<package_target>_<snake_case_file>` and give it only the deps its imports need.
  A shared list such as `_ENDPOINT_DEPS` in the `BUILD.bazel` for the deps every file uses is fine.
- The package's Guice module (`InsiderEndpointsModule`, `InsiderJobHandlersModule`, ...) keeps the
  original target name and depends on every per-file target. It is wiring: only the app and
  integration tests should depend on it.
- If the files are `internal`, give every per-file target the same
  `module_name = "<original_target>"`, so the module target and the testFixtures can `associates`
  them. A per-file target that uses another file's `internal` members associates that target.
  `associates` is not transitive: each target associates every per-file target it uses directly.
- Add direct deps for anything a per-file target was getting transitively through the old target;
  strict deps reports these once the old target is gone.
- A helper or base class that a few siblings share (a common job computation service, an
  `internal` data provider base class) gets its own target that those siblings depend on or
  associate. Do not leave it in a residual that everything reaches.
- Split the tests the same way: one unit test target per test file, associating only its class.
- Repoint every consumer at only the per-file targets its sources import. This matters most for
  jobs: a service that enqueues one job should reach that job, not all of them. Then run Remedy G
  over the consumers, because a per-package rewrite tends to give each rule every target any file
  in its package uses.
- Dozens of new `-sources.jar` entries can make the main-root detekt command too long. Give the
  package its own `detekt_test` instead of adding more `extra_srcjars`. Replace or remove any
  `defs.bzl` constant that named the old target.

Before splitting, confirm some in-scope test actually reaches the package: a source target that
re-runs no unit or component test is missing from the grid, and splitting it lowers nothing.
Splitting insider job handlers left the totals unchanged because only integration tests depended on
them. Mention this to the user rather than committing a change the number cannot justify.

Each such split is usually its own PR. A per-file split that lowers reruns but falls short of
**min-savings** is still kept when it raises no type: it is what lets the later Remedy G pass narrow
each consumer, so judge the splits and that pass together. Splitting insider tasks and jobs saved
3.5% each on their own; the Remedy G pass over them and their siblings then saved 17%. After a run
of per-file splits, do a dedicated Remedy G
pass: one such pass took a folder from 3,324 to 2,762 unit reruns. Expect the win to scale with the number of files in the
package times the test methods that reached it: splitting 14 endpoints took one folder from 14,711
to 11,815 unit reruns, while splitting 20 Dynamo providers in the same folder saved 31.

### Order that has worked

On retailers-insider this order took unit reruns from 15,649 to 895. Use it as the default plan,
and let `--top` pick the next package within each step:

1. Per-file splits of the independent kinds: endpoints, tasks, jobs, then small logic, impl, api
   and contract packages, then persistence and data providers.
2. A Remedy G pass over every target touched in step 1.
3. Remedy I for widely used targets outside the folder that tie back into it (event consumers,
   files that enqueue the folder's jobs).
4. Remedy A for each test that still `associates` or depends on a whole package.
5. Remedy H for component tests that boot the app module.

## Step 2: Diagnose one hotspot

For the top test target, find **why** it reaches each large source target. Do not guess from names.

```bash
# What the test declares directly
bazel query "labels(deps, <test>) + labels(associates, <test>)"
# The path from the test to each heavy target, in one query
bazel query "somepath(<test>, set(<heavy_1> <heavy_2>))"
# What the test's sources actually import
grep -h "^import com.faire" <test srcs> | sort -u
```

Then classify the edge. Each class has a matching remedy in Step 3.

| Diagnosis                                                                                                               | Remedy                                  |
| ----------------------------------------------------------------------------------------------------------------------- | --------------------------------------- |
| Test `associates`/depends on a whole package but exercises one or two classes in it                                     | A. Extract the class under test         |
| Consumers each use one or two files of the package (see the kinds listed)                                               | Per-file targets (Common optimizations) |
| A target is heavy only because a few of its files use a heavy dep                                                       | B. Move those files out                 |
| Consumers depend on a target for its interfaces/contracts, but the target also holds the implementations and their deps | C. api/impl split                       |
| Consumers depend on a heavy provider (Dynamo, a big service) for one narrow operation or DTO                            | D. Narrow interface, bound in the impl  |
| The only reason a target reaches another is a Guice `install(...)` or multibinder                                       | E. Hoist the wiring                     |
| A test fixture / `testFixtures` target drags in the app or a wide umbrella                                              | F. Split the fixture                    |
| A dep is declared but none of the rule's own sources reference it                                                       | G. Drop the unused dep                  |
| A unit-style test boots the whole app module only for setup                                                             | H. Move to a narrower component module  |
| The path runs through a shared target **outside** the folder that a few of its files tie back into the folder           | I. Move those files out upstream        |

Several may apply along one path; fix the edge nearest the test first, re-measure, then continue.

## Step 3: Apply exactly one remedy

Load `split-bazel-targets` before any target split: it covers `glob` auto-exclusion, `internal`
crossings, `associates` cascades, generated sources, plugin config and detekt srcjars, and those
rules all apply here, including its sections on target size, "One Extraction May Want Two
Targets", wiring-only dependencies and never using `exports`. What follows is the rerun-specific
layer on top of it.

**A. Extract the class under test.** Move the class (and only what it needs) into a new
`kt_jvm_library` in the same directory or a subdirectory. Repoint every caller whose sources use
the class at the new target, and the test's `associates` too. The residual target depends on the
new one only if its own sources use the class; never make it depend on or `associates` the new
target just so callers keep compiling, since that keeps the class on every residual consumer's
classpath and they keep re-running when it changes. Leave a target whole when a code generator
requires it (for example the producers KSP processor needs the full producer graph in one module)
and say so in the commit.

**B. Move the heavy-dep files out.** When only N files in a target use some heavy dep (jobs,
pipeline, persistence), move exactly those files to a sibling target (e.g. `<name>_write`) and move
the heavy dep with them. Point only the consumers of those files at the new target.

**C. api/impl split.** Split as `split-bazel-targets` describes, putting any single symbol other
targets import into the api target too. Repoint every consumer at the api target unless its sources
name an implementation, and confirm with `bazel query "somepath(<consumer>, <impl>)"` returning
empty. A class moving to the api target may need to become `public` along with the methods its
callers use; keep `@Inject` constructors `internal` (`InjectableConstructorShouldBeInternal`).

**D. Narrow interface, bound in the impl.** When callers need one operation from a heavy
dependency, add an interface to the api target **named for that operation** (e.g.
`InsiderBrandPredictionPresenceResolver`, not `InsiderDynamoHelper`), implement it in the impl
target with the heavy dependency, and bind it in the impl's Guice module:

```kotlin
bind<InsiderBrandPredictionPresenceResolver>().to<RealInsiderBrandPredictionPresenceResolver>()
```

Callers inject the interface and drop their dep on the heavy target. Tests of the callers then
use a fake or a mock of the interface instead of the heavy target. Only introduce an interface when
it removes a real edge from a test; an interface with one caller and no test benefit is noise.

**E. Hoist the wiring.** Multibinders count as wiring too: move them into a module owned by the
extracted package, installed from the root module, so the residual drops the dep.

**F. Split the fixture.** Move helpers that do not need the app into a narrow fixture target.
Do not have the umbrella fixture `exports` the narrow target: that keeps it on the classpath of
every test on the umbrella. Point each test that uses the moved helpers at the narrow target
directly.

**G. Drop unused deps.** For each first-party dep on the rule, grep the rule's own `srcs` for an
import from it. Remove deps no source references, unless the only reference is a KDoc link.

**H. Narrow the component module.** A component test that installs the full app module for a
few services can usually install the service's base/bare-minimum module plus the real classes under
test. Follow `create-component-test` for picking the smallest injector. If no such module exists,
create one: move the bare-minimum modules out of the app target into a `<service>_base` target the
app associates (insider's `RetailersBaseModule`), then add a `Test<Service>BaseModule` in a
testFixtures target that depends on that base instead of the app. Watch for:

- config resources (`<service>-common.yaml`, `<service>-testing.yaml`) that were only on the app
  target's classpath: attach them to the base target, or tests that skip the app cannot load them
- overrides of app modules that the base module no longer installs: bind the fake directly
  (`FakeConversionRateRetriever`) instead of overriding
- keeping the old `Test<Service>Module` building on the new base so its callers are unchanged

Moving two insider component tests onto such a base module took component reruns from 2,214 to 478.

**I. Move the tie-back files out upstream.** The grid only shows targets under the folder, but many
tests reach the folder through a widely used target outside it (the service's `*_persistence`, for
example). When `somepath` runs through such a target, find the few files in it that import the
folder (event consumers, replication code, tasks that enqueue the folder's jobs) and move them into a
separate target, such as `<target>_replication`, that associates the original. Only the app and the
tests of those files depend on it. Moving 18 job-enqueueing files out of `retailers_persistence`
took insider unit reruns from 2,762 to 1,984. This edits code outside the folder, so say so in the
PR.

Never, in any remedy:

- widen visibility to satisfy wiring left in the wrong target
- delete, disable or weaken a test to drop it from the grid
- move a test to a different test type just to leave the in-scope types; changing a test's level
  requires the `kotlin-testing` skill's justification

## Step 4: Measure, then verify

Re-measure first. The tool only runs `bazel query`, so it is cheap, and a query failure already
shows a broken BUILD graph:

```bash
bazel run //tools/test_impact_viz -- <folder> --out <scratch>/impact.html --json-out <scratch>/after.json --baseline <scratch>/before.json --top 10
```

Revert and return to Step 2 with the next hotspot, without building anything, when either:

- any in-scope type went up, or
- none went down by at least **min-savings** of its total before the change, and it is not an
  enabling per-file split (see Common optimizations). Mention it in the final summary so the user
  can choose to keep it with a lower threshold.

Every other change is kept: verify it, targeting what changed rather than the whole repo (see
`run-bazel` for flags).
Put the changed and new targets, the service binary, the affected unit and component test targets,
and the folder's detekt targets in one pattern file so Bazel analyzes once:

```bash
CHANGED="set(//<pkg>:<target_a> //<pkg>:<target_b>)"
bazel query --keep_going \
  "tests(rdeps(//<folder>/..., ${CHANGED})) except attr(tags, manual, //<folder>/...)" \
  > <scratch>/tests.txt
bazel query 'attr(name, "^detekt", //<folder>/...)' > <scratch>/verify_targets.txt
grep -v /src/integrationTest/ <scratch>/tests.txt >> <scratch>/verify_targets.txt
# append the changed packages (//<pkg>:all) and the service binary
bazel test --keep_going --target_pattern_file=<scratch>/verify_targets.txt
bazel run //bazel/detekt:verify_kotlin_files_have_detekt_targets -- --directory=<folder>
grep /src/integrationTest/ <scratch>/tests.txt > <scratch>/itests.txt
bazel build --keep_going --target_pattern_file=<scratch>/itests.txt
```

- Use the folder as the `rdeps` universe, not the whole service or repo. A wider universe can pull
  in targets whose external repositories cannot be fetched locally (OCI base images, for example),
  and the query then fails before returning anything.
- Exclude `manual` targets. `tests()` otherwise returns the internal `_inner`/`_wrapped` targets
  that component and integration test macros generate. Run on their own, they fail because
  nothing starts their sidecars (CockroachDB, for example), even when the public test passes.
- In zsh, write labels held in variables as `${VAR}:target`, never `$VAR:target`: zsh reads
  `:t`, `:r`, `:h` and similar as path modifiers and quietly rewrites the label.

The detekt query only needs re-running after a remedy that adds or renames a target (A, B, C, F, I,
per-file splits).
`bazel test` builds detekt targets named in the pattern but never runs detekt on its own, and the
mapping check must be `bazel run`: building or testing it only builds the checker. Integration
tests stay out of the test pattern file: the last command only builds them, and they are not run
without the user's approval.

When everything passes, commit with the unit and component delta lines, stack the next branch on it, copy `after.json`
over `before.json`, and loop to Step 2 with the new top hotspot, unless the run has kept
**max-changes** changes.

## When to stop

Stop and summarize for the user when:

- the run has kept **max-changes** changes (PRs, or commits on the single branch), or
- every step in "Order that has worked" has been tried and no remaining hotspot can plausibly meet
  **min-savings**. Fixing one test target saves at most its
  share in the `--top` output, and splitting one source target saves at most its share, so once
  every listed test and source target is below the threshold, stop without trying them. (A pass
  that touches many targets at once, such as Remedy G, can still beat this; try it once before
  stopping.) Or
- the top remaining hotspots need a production refactor beyond moving files and adding interfaces
  (breaking a real dependency cycle, redesigning a service), or
- a hotspot is a test that legitimately exercises most of the folder.

The summary lists each PR with its delta, the starting and ending totals per type, and the
remaining top hotspots with the reason each was left.
