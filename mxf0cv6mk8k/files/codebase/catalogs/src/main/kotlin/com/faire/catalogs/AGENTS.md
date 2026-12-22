# Agent guidance for the catalogs root package (`com.faire.catalogs`)

When creating, modifying, or deleting code in this folder or subfolders, ensure the code follows the
following rules. Rules 1 and 2 cover the root package itself, rule 3 covers the layout of every feature
folder, and rule 4 applies everywhere in the root module.

This package is the `//catalogs/src/main/kotlin:catalogs` module: the deployable app plus the wiring that
installs the `catalogs-*` subprojects. Domain code, entities, and most endpoints live in those subprojects
(see `catalogs/AGENTS.md`), not here. Do not add product features to this folder; put them in the matching
`catalogs-*` subproject.

## Root package

1: The directories should match the following structure:

```plaintext
current directory
|- events/
|   "Event consumers owned by the root module, and the Guice module that installs them"
|- false_oos/
|   "The false out-of-stock nudge feature. A feature folder, see rule 3."
|- post_transaction_work/
|   "Durable post-transaction work library (store, publisher, worker). A self-contained library with its own
|    README.md and its own Bazel targets, see rule 1a."
|- ecl/
|   "Entity change log recorder wiring for the service"
|- money/
|   "Currency conversion rate wiring (module and data loader)"
|- search/
|   "Elasticsearch primary cluster wiring"
```

Anything that does not fit one of these folders (`CatalogsApp`, `CatalogsAppConfig`, `CatalogsModule`,
`CatalogsCommonModule`, `CatalogsStringsBundleProvider`, and bindings that only adapt a subproject API for local
use) stays at the root of this folder, referred to below as the residual folder. Feature code goes in its own
feature folder here, with its own folder tree, not in the residual folder.

- **New code must not add a root `persistence/` or `replication/` folder.** Entities, queries, and caches that
  the whole service shares live in the `catalogs-*-persistence` subprojects. A root feature that owns tables
  keeps them in its own `<feature>/persistence/` folder, as `false_oos/` does. Event consumers still in a root
  `persistence/` or `replication/` folder are legacy and belong in `events/`.
- **`events/` sits above the rest of the root module.** The residual folder installs it, so it must not
  reference the residual folder or any feature folder. If `events/` has its own `BUILD.bazel`, adding a file
  joins its target via the `glob`, but a new dependency has to be added there. The Guice module in `events/`
  should be public so the residual folder can install it while the consumers it binds stay `internal`. A new
  event consumer owned by this module is installed from that module, not from `CatalogsCommonModule`.
- **Event consumers for a feature folder live in the feature's own `events/` folder.** Event consumers that
  replicate data for the `catalogs-*-persistence` entities belong next to their entities in the subproject; the
  root `events/` folder only holds consumers the root module already owns.
- **Tests mirror this layout.** A test for `events/Foo.kt` lives in `events/` under `src/test/`,
  `src/componentTest/`, or `src/integrationTest/`, and fixtures for it under the same path in
  `src/testFixtures/`. Tests associate `//catalogs/src/main/kotlin:catalogs` to see `internal` declarations of
  the root module; a folder split into its own Bazel target is not associated, so tests drive it through the
  Guice graph rather than by naming its `internal` classes.
- **Detekt analyzes each target on its own.** Every `BUILD.bazel` here calls `catalogs_detekt_main` for its
  library. The `organize-folders` skill (`.agents/skills/organize-folders/SKILL.md` from the repo root) has the check
  to run after adding or moving a `BUILD.bazel`.

1a: `post_transaction_work/` is a reusable library, not a feature folder. Its `post_transaction_work_api`
target is what other `catalogs-*` subprojects depend on, so keep the public package
`com.faire.catalogs.post_transaction_work` stable, and keep `backfill/` as its own target. Read its `README.md`
before changing it. Do not reshape it into the feature layout in rule 3.

2: Guice modules should live at the root of this folder, or colocated with the code they wire:

- `CatalogsEventsModule` belongs in `events/` and installs the event consumers.
- `false_oos/FalseOosModule` registers the false-OOS entity and binds its data loaders.
- `false_oos/FalseOosWebActionsModule` installs the false-OOS endpoints and event consumer; it is loaded only
  by `CatalogsModule`, not by tests.
- `CatalogsCommonModule` installs the modules shared by the app and the tests, and `CatalogsModule` adds the
  production-only wiring.

A new job handler, event consumer, or entity registration is wired in its own folder's module, not in
`CatalogsModule`.

## Feature folders

3: Each feature folder (`false_oos/`) should match the following structure. A feature only has the folders it
needs. In the rest of this section, "this folder" means the feature folder.

```plaintext
feature folder
|- endpoint/
|   "All API endpoints, both service-to-service RPCs and HTTP endpoints exposed to clients."
|- persistence/
| |- dynamo/
| |   "Data providers that load data from DynamoDB"
| |- redis/
| |   "Data providers that load data from Redis, including those hydrated from S3"
| |- cache/
| |   "Read-through caches over DB entities, and Redis-backed invalidation caches"
| |- queries/
| |   "*Queries classes that operate on Hibernate DB entities"
| |- entities/
|     "Hibernate DB entities, the enums they persist, plus the AbstractEntitiesModule that registers them"
|- backfill/
|   "Backfills that operate over DB entities"
|- jobs/
|   "Jobs which are public and can be published from other folders"
| |- handlers/
|     "Job handlers which should be internal and a public Guice module binding them"
|- events/
|   "Event consumers"
|- service/
|   "The business logic of the codebase. Can contain as many sub-folders as makes sense"
|- task/
    "Tasks that run on a regular cadence or are triggered manually."
```

Anything that does not fit one of these folders (root Guice modules, shared constants) stays at the root of the
feature folder, referred to below as the feature's residual folder.

- **Every dependency is one-way.** The layers stack as
  `persistence/*` and `jobs/` -> `service/` -> `endpoint/`, `task/`, `backfill/`, `jobs/handlers/`,
  `events/` -> the feature's residual folder. Nothing outside `endpoint/`, `task/`, `backfill/`,
  `jobs/handlers/`, or `events/` may reference anything inside them; nothing inside `service/` may reference
  the feature's residual folder or any folder above it; and nothing inside a `persistence/` subfolder may
  reference `service/`, the feature's residual folder, or a `persistence/` subfolder that already depends on
  it. A KDoc mention of a higher layer is written in backticks, not as a `[link]`, so it needs no import.
- `endpoint/` or `task/` reaching for a `persistence/` query or entity is the signal that the logic itself is
  misplaced: it belongs in a service class that they depend on instead. `backfill/` is the exception: sweeping
  a table is a backfill's whole purpose, so it reads `persistence/` directly.
- **Tests mirror this layout.** A test for `service/foo/Bar.kt` lives at `service/foo/BarTest.kt` under
  whichever of `src/test`, `src/componentTest`, `src/integrationTest` holds it, and fixtures for it under the
  same path in `src/testFixtures`. A feature's unit tests may share one target that globs `**/*Test.kt`; a
  component test with `auto_expand` needs its own `BUILD.bazel` in the folder that holds it.
- **Settings live in a `settings/` folder.** Setting definitions for a feature (for example
  `com.faire.catalogs.products.settings.CatalogsProductsSetting`) live in the feature's `settings/` folder with
  their configuration modules under `src/settingsValues/kotlin` at the same path. Settings used across several
  features live in `com.faire.catalogs.settings`.

## Coding rules

4: Utility and extension functions should live at the narrowest scope that covers all their callers: at the
bottom of the file for a single caller, in an `*Extensions.kt` file within the folder when several callers
share one folder, and at the root of a feature folder only when callers span multiple top-level folders and
none of them is `service/` or a `persistence/` subfolder - those cannot see the residual folder, so a helper
they share belongs in the lowest folder that covers its callers. Do not create an `extensions/`, `util/`, or
`utils/` folder - helpers belong with the layer that uses them. See `styleguide/kotlin/functions-and-lambdas.md`
for visibility rules.

Write an extension function only when you do not own the receiver type: a type from another module, a
generated proto, or a stdlib type such as `Map`. If the receiver is declared under this folder, add a member
function to that class instead. Visibility is not a reason to reach for an extension: an `internal fun` member
on a public class is fine. Do not add a `*Extensions.kt` file for a type this folder owns.
