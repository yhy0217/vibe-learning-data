---
name: organize-folders
description: >-
  Reorganize the Kotlin code under a given folder into the standard layered layout (endpoint/, persistence/{dynamo,redis,cache,queries,entities}/, backfill/,
  jobs/, jobs/handlers/, events/, service/, task/), moving every file with `git mv` so history is
  kept, fixing packages, imports, and Bazel wiring, and then writing an AGENTS.md that pins the new
  layout for future changes. Use when the user says "organize folders", "organize this package",
  "restructure this folder into the standard layout", or
  passes a path to `/organize-folders`. Do NOT use to decide which project or service code belongs
  in (use `service-layout`), or to split an already-organized folder into more Bazel targets (use
  `split-bazel-targets`).
disable-model-invocation: true
metadata:
  product_area: AI_TOOLS
  id: e3f3443c-93fc-446a-a543-b8e006146c72
  version: 3
---

# Organize folders

Input: one path. The target layout and the rules that come with it are in
[references/folder-structure.md](references/folder-structure.md) — read it before starting.

## 1. Resolve the root

- Resolve the path to a **package root under `src/main/kotlin`**, e.g.
  `foo/foo-bar/src/main/kotlin/com/faire/foo/bar/`. If the user gave a module directory
  (`foo/foo-bar`), descend through `src/main/kotlin` to the deepest directory that is the common
  package prefix of all its `.kt` files. Call this `ROOT` and its package `ROOT_PKG`.
- Stop and ask if the path resolves to more than one module, sits under the nested `backend/`
  monolith (load `monolith-package-routing` first — reorganizing there may be the wrong move), or
  already has an `AGENTS.md` describing a different layout.
- Require a clean working tree (`git status --porcelain` empty). Branch from `green` per the
  repo's branching rules if the current branch is `green`/`main`.
- The mirrored test roots are the same relative path under `src/test/kotlin`,
  `src/componentTest/kotlin`, `src/integrationTest/kotlin`, and `src/testFixtures/kotlin` of the
  same module. Note which exist.

## 2. Classify every file

List every `.kt` file under `ROOT` (recursively) and assign each a destination folder. Classify on
what the file declares, not on its current folder name. First match wins:

| Signal in the file                                                                        | Destination                                                                  |
| ----------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------- |
| Extends `WebAction`, or is an RPC/HTTP endpoint (`@Get`/`@Post`/`*Api`/`*Action`)         | `endpoint/`                                                                  |
| Extends `DbEntity` / `DbReplicatedEntity`, or is an `AbstractEntitiesModule`              | `persistence/entities/`                                                      |
| `*Queries` object/class over Hibernate entities (Yawn criteria, `session.query`)          | `persistence/queries/`                                                       |
| `DynamoBackedDataProvider`, Dynamo table models, Dynamo-backed providers                  | `persistence/dynamo/` (models in `persistence/dynamo/model/`)                |
| `RegionalRedisBackedDataProvider` or other Redis/S3-hydrated data providers               | `persistence/redis/`                                                         |
| Read-through cache over DB entities (`RedisOnlyCacheProvider`, `*Cache` loading entities) | `persistence/cache/`                                                         |
| Extends `Backfill` / backfill configs and partition providers                             | `backfill/`                                                                  |
| Implements `JobHandler`                                                                   | `jobs/handlers/`                                                             |
| Extends `MqJob` (job payload / publishable job definition)                                | `jobs/`                                                                      |
| Implements `EventConsumer`                                                                | `events/`                                                                    |
| Implements `Task`                                                                         | `task/`                                                                      |
| Guice module                                                                              | colocated with what it wires (see rule 2); root Guice modules stay in `ROOT` |
| Everything else with business logic                                                       | `service/`                                                                   |
| Constants/helpers used across several top-level folders                                   | per rule 3 of the reference                                                  |

Rules while classifying:

- Files already in the right place do not move.
- Keep existing sub-grouping when moving into `service/`: `ROOT/membership/Foo.kt` becomes
  `service/membership/Foo.kt`, not `service/Foo.kt`. Only invent new `service/` sub-folders if the
  user asks.
- A Guice module that installs classes from several destinations: place it with the layer it
  mostly wires, and note it for step 5 (it may need splitting per rule 2). Do not split it without
  asking.
- A file whose top-level declarations belong in different destinations: flag it; do not split it
  as part of this skill unless the user approves.
- A file that fits nothing: leave it in `ROOT` and list it in the plan.

Each test/fixture file follows the class it tests: `src/test/.../ROOT/Foo/BarTest.kt` for
`ROOT/Foo/Bar.kt` moves to the same destination the main file does. Tests without a matching main
file are classified by the same table on the code they exercise.

## 3. Get approval

Show the plan before touching anything: a table of `from -> to` grouped by destination (main and
test files), plus the flagged files from step 2. Ask the user to approve or adjust. Do not move
files until they approve.

## 4. Move with `git mv`

- Every move is `mkdir -p <dest-dir> && git mv <src> <dest>`. Never `mv`, `cp` + `rm`, or
  rewrite-and-delete: history must follow the file.
- Move `BUILD.bazel`-free files first. If a source directory contains a `BUILD.bazel`, decide in
  step 6 whether it moves with its files or is rewritten; do not `git mv` it blindly.
- Do not edit file contents in this step. Keeping the move a pure rename maximizes git's rename
  detection. If the user asks for commits, commit the pure moves on their own first
  (`Move <module> files into standard folder layout`), then the edits from steps 5–7 in a second
  commit.
- After moving, remove directories left empty (`find <dir> -type d -empty -delete`, scoped to the
  source and test roots).

## 5. Fix packages and references

For each moved file, the new package is `ROOT_PKG` + its path under `ROOT`.

1. Rewrite the `package` line of every moved file.
2. Build a map of old FQN -> new FQN for every top-level declaration in the moved files (classes,
   objects, interfaces, top-level functions and properties, typealiases).
3. Update references repo-wide, not just in the module: `rg -l '<old package>\.' --type-add
'k:*.{kt,kts}' -t k` and rewrite explicit imports. Also update wildcard imports
   (`import <old package>.*`) — add imports for the new packages they now need.
4. Files that used to share a package with a moved declaration referenced it without an import.
   Add the missing imports: in every file under `ROOT` and the mirrored test roots, add an import
   for each moved declaration it references by simple name that is no longer in its own package.
   The compiler in step 7 catches what this misses.
5. Search non-Kotlin files for the old FQNs and package paths and update them: `BUILD.bazel`
   (explicit `srcs`, `main_class`, `test_class`), `*.yaml`/`*.json` configs, proto options,
   `META-INF/services`, detekt baselines, and markdown docs (feature guides, `AGENTS.md`).
6. Widen visibility only where the build requires it, following the reference's rules (widen the
   type, keep `@Inject internal constructor`). Record every widening for the summary.

## 6. Bazel wiring

- If the module compiles `src/main` with a single recursive `glob(["**/*.kt"])`, the moves need no
  `BUILD.bazel` changes; do the same check for each test source set.
- If a moved-from directory had its own `BUILD.bazel` (a split target), keep the target where its
  files now live: `git mv` the `BUILD.bazel` along with them when the whole directory moved
  together, and update its package path in every label that references it
  (`rg '//<old/path>:'`), `extra_srcjars` on the module's `detekt_main`, and any label lists in
  `.bzl` files. If its files were scattered to several destinations, stop and ask.
- Do not create new split targets as part of this skill. Mention in the summary which folders look
  like leaves worth splitting later with `split-bazel-targets`.
- Run `bazel run //bazel/detekt:verify_kotlin_files_have_detekt_targets -- --directory=<module>`
  whenever a `BUILD.bazel` moved or was edited.

## 7. Validate

Load `run-bazel` for flags. Scope everything to the module and to other modules whose files you
edited in step 5:

- Build every `src/main` target and every test target (`bazel build`), and run unit and component
  tests (`bazel test`).
- Build the detekt targets for each source set explicitly; `bazel test` does not run detekt.
- Build integration test targets but do not run them unless the user says to.
- Fix failures by adjusting imports, packages, labels, and visibility — never by moving a file back
  to a folder that contradicts the plan without telling the user.

## 8. Write AGENTS.md

Render [references/folder-structure.md](references/folder-structure.md) into `ROOT/AGENTS.md`
following the instructions at the top of that file. Include the `split-targets` blocks only if
`ROOT` now contains more than one `kt_jvm_library` target. Replace example placeholders with real
files from the organized code.

If a `CLAUDE.md` in the module or an ancestor explicitly lists nested `AGENTS.md` files, add the
new one there too. If `ROOT/AGENTS.md` already exists, merge: keep its existing rules, replace
any conflicting layout description with the new one, and show the user the diff.

## 9. Summarize

Report: number of files moved (main vs test), files left in `ROOT` and why, flagged files and
modules, visibility widenings, BUILD/label edits, validation results (with failures verbatim), and
candidate folders for a later Bazel split. Do not commit or push unless the user asks.
