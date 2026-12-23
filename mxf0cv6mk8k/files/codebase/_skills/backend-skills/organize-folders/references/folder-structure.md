# Folder structure template

This file is both the target layout the skill moves code into and the
template for the `AGENTS.md` written at the end.

When rendering it as the new `AGENTS.md`:

- Replace `{module}` with the organized folder's path relative to the repo root (e.g.
  `foo/foo-bar`).
- Replace `{ServiceName}` with the prefix used by the folder's root Guice modules (e.g.
  `FooBar`).
- Keep every folder in the rule 1 tree, including ones that are empty today, so future code has a
  home. Drop a `service/` sub-folder example only when it names something that does not exist.
- Keep the blocks between `<!-- IF split-targets -->` and `<!-- END split-targets -->` only when
  the folder has more than one Bazel `kt_jvm_library` target under `src/main` (a `BUILD.bazel` in a
  sub-folder). Delete them otherwise. Delete the marker comments either way.
- Replace each `<!-- EXAMPLE: ... -->` with a real file or folder from the organized code that
  demonstrates the rule, or delete the sentence that references it if none exists.
- Copy only the contents of the fenced block below, without the fence.

````markdown
# Agent guidance for {module}

When creating, modifying, or deleting code in this folder or subfolders, ensure the code follows the
following rules:

## Rules

1: The directories should match the following structure:

```plaintext
current directory
|- endpoint/
|   "All API endpoints, both service-to-service RPCs and HTTP endpoints exposed to clients."
|- persistence/
| |- dynamo/
| |   "Data providers that load data from DynamoDB"
| |- redis/
| |   "Data providers that load data from Redis, including those hydrated from S3"
| |- cache/
| |   "Read-through caches over DB entities"
| |- queries/
| |   "*Queries classes that operate on Hibernate DB entities"
| |- entities/
|     "Hibernate DB entities, plus the AbstractEntitiesModule that registers them"
|- backfill/
|   "Backfills that operate over DB entities"
|- jobs/
|   "Jobs which are public and can be published from other folders"
| |- handlers/
  |    "Job handlers which should be internal and a public Guice module binding them"
|- events/
|   "Event consumers"
|- service/
|   "The business logic of the codebase. Can contain as many sub-folders as makes sense"
|- task/
    "Tasks that run on a regular cadence or are triggered manually."
```

Anything that does not fit one of these folders (root Guice modules, shared constants) stays at the
root of this folder, referred to below as the residual folder.

- **Every dependency is one-way.** The layers stack as
  `persistence/*` and `jobs/` -> `service/` -> `endpoint/`, `task/`, `backfill/`, `jobs/handlers/`,
  `events/` -> the residual folder. Nothing outside `endpoint/`, `task/`, `backfill/`,
  `jobs/handlers/`, or `events/` may reference anything inside them; nothing inside `service/` may
  reference the residual folder or any folder above it; and nothing inside a `persistence/`
  subfolder may reference `service/`, the residual folder, or a `persistence/` subfolder that
  already depends on it.
  <!-- IF split-targets -->
  Either direction would be a Bazel cycle, not just a layering smell. Adding a file to a folder
  joins its target automatically via the `glob`, but a new third-party or `//core` dependency has
  to be added to that folder's `BUILD.bazel`.
- **`service/` sub-folders stack one-way too.** A `service/` sub-folder may be split into its own
  Bazel target so that tests and consumers stop compiling against all of `service/`. A split
  sub-folder is a layer _below_ the rest of `service/`: it must not reference the rest of
  `service/`, and ideally nothing under `service/` references it either, so that the residual
  target does not depend on it at all. A sub-folder is therefore only worth splitting when it is
  already a leaf. Once split, adding a file there joins the sub-folder's target, not `service/`'s.
- **A split `service/` sub-folder can carry its own api/impl pair.** Where consumers only need the
  interface, give the sub-folder a `*_api` target holding the interfaces and an impl target holding
  the bindings, in one `BUILD.bazel`. Each new target needs its own `-sources.jar` entry and stable
  label, same as any other split.
- **A `service` api target's explicit src list cannot name files in a split `service/`
  sub-folder.** A src list cannot cross a Bazel package boundary, so splitting a sub-folder means
  removing its entries from that list. Point each real consumer at the sub-folder's target instead.
  Do not paper over the removal by adding the sub-target to `exports` on the api target: exporting
  hands it to every consumer of the api target transitively, which hides who actually uses the
  sub-folder and rebuilds the broad dependency the split exists to remove.
- **Nothing in this module depends on the residual target.** A split folder listing the residual
  target in its `deps` is either stale or borrowing that target's transitive classpath - name the
  real dependency instead. `bazel run //bazel:unused_deps` finds the first case; dropping the edge
  and reading the strict-deps "Please add the following dependencies" output finds the second.
- **A split folder only sees the public surface of what it depends on, and exposes only its own
public surface to its consumers.** For `endpoint/`, `task/`, `backfill/`, `jobs/handlers/`, and
`events/`, a `service/` or `jobs/` declaration they touch must be public, and it stays public
deliberately - it is the service layer's API. For a `persistence/` subfolder, the entities,
`*Queries` objects, caches, and data providers that `service/` and the residual folder use are
public for the same reason. Everything else stays `internal` and is unreachable by design. When
widening a declaration, widen the type only; leave `@Inject internal constructor` alone (write
`class Foo @Inject internal constructor(...)`). A yawn-generated `Db*Table` inherits its
entity's visibility, so widen the entity to reach the table. If widening one type forces a second
type public to satisfy Kotlin's "public API exposes internal type" rule, prefer lifting the
exposed type to its own top-level file over widening its enclosing class.
<!-- END split-targets -->
- `endpoint/` or `task/` reaching for a `persistence/` query or entity is the signal that the logic
itself is misplaced: it belongs in a service class that they depend on instead.
`backfill/` is the exception: sweeping a table is a backfill's whole purpose, so it reads
`persistence/` directly and publishes the same `jobs/` payloads the event-driven path does.
<!-- IF split-targets -->
- **Tests reach a split folder from its own test source folder.** Unit tests under
  `src/test/.../<folder>` associate that folder's target rather than the residual, and cannot
  associate both - Bazel refuses `associates` spanning two Kotlin modules. Anything outside the
  package, integration tests especially, drives the split code through helper extensions in
  `src/testFixtures/.../<folder>/`, which is a matching split target.
- **Detekt still analyzes the whole folder as one module.** Each split target contributes its
`-sources.jar` to `extra_srcjars` on the module's `detekt_main` target. A new split folder has to
be added there or its sources go unlinted.
<!-- END split-targets -->
- **Tests mirror this layout.** A test for `service/foo/Bar.kt` lives at `service/foo/BarTest.kt`
  under whichever of `src/test`, `src/componentTest`, `src/integrationTest` holds it, and fixtures
  for it under the same path in `src/testFixtures`.

2: Guice modules should live at the root of this folder, or colocated with the code they wire (for
example, the `AbstractEntitiesModule` listing the entities alongside them in
`persistence/entities/`).

<!-- IF split-targets -->

Wiring for a split folder is the one case where placement is forced rather than preferred: every
`install(WebActionModule.create<...>())` belongs in a Guice module in `endpoint/`, every
`install(TaskConfiguration.builder<...>().buildModule())` in a Guice module in `task/`, every
`install(BackfillModule.create<...>())` in a Guice module in `backfill/`, and every
`install(BatchEventConsumerModule.create<...>())` / `install(SingleEventConsumerModule.create<...>())`
in a Guice module in `events/`. All of those modules are public and installed by
`{ServiceName}CommonModule`. Wiring any of them from a module at the root of this folder would make
the residual target depend on the split folder and reintroduce the cycle. Colocating the module is
also what lets the classes it wires stay `internal`.

`service/` is the same case in the opposite direction: the residual folder may install the service
layer, but it cannot name the classes it binds. Every binding whose implementation lives under
`service/` goes in a public Guice module in `service/`, so the classes it wires stay `internal`.

A split `service/` sub-folder inverts this again: the `service/` module sits in the parent target
and so cannot name an `internal` class in a sub-folder target. Give the sub-folder its own public
Guice module and install it from the root module, as a sibling of the `service/` module rather
than from inside it. Widening an implementation to public just so a module in a parent target can
bind it is the wrong fix.

<!-- END split-targets -->

3: Utility and extension functions should live at the narrowest scope that covers all their callers:
at the bottom of the file for a single caller, in an `*Extensions.kt` file within the folder when
several callers share one folder, and at the root of this folder only when callers span multiple
top-level folders and none of them is `service/` or a `persistence/` subfolder - those cannot see
the residual folder, so a helper they share belongs in the lowest folder that covers its callers.
Do not create an `extensions/`, `util/`, or `utils/` folder — helpers belong with the layer that
uses them. See `styleguide/kotlin/functions-and-lambdas.md` for visibility rules.

Write an extension function only when you do not own the receiver type: a type from another
module, a generated proto, or a stdlib type such as `Map`. If the receiver is declared under this
folder, add a member function to that class instead and put it next to the methods it resembles —
an extension there is just a method in the wrong file, and it hides the new behavior from anyone
reading the class. Visibility is not a reason to reach for an extension: an `internal fun` member
on a public class is fine, and it is how you return a type that is itself `internal`. Do not add a
`*Extensions.kt` file for a type this folder owns.
````
