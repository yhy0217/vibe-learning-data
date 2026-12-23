# Seed 1: per-candidate recipe prompt

## Background

- Conventions you must apply (read both once, first):

  - `.agents/skills/component-test-conversion-review/references/component-test-conventions.md`
  - `.agents/skills/component-test-conversion-review/SKILL.md`

    Key points: component tests use `BackendComponentTestRule.Builder().withClassUnderTest(...)` (or explicit binds when
    justified); bind real collaborators first, then shared `Fake*/Noop*/Test*` fixtures from `testFixtures`, `mockk` last
    (never hand-rolled private doubles of production interfaces); seed through canonical `*DbSeeder`s /
    `*ComponentTestFixture`s / `ServiceEventFixture` (add a defaulted param rather than a private helper); keep integration
    tests only where they earn it (API/Action serialization, auth/session, framework/DI wiring, async handoffs — typically
    one happy path per ingress point); a deletion needs a per-deleted-case map to existing coverage verified by reading.

- Useful references: existing component tests in the same module (`<module>/src/componentTest/...`) and their BUILD.bazel
  targets (e.g. `kt_jvm_backend_h2_component_test_faire`), shared component test modules/fixtures
  (`**/*ComponentTestModule*.kt`, `**/*ComponentTestFixture*.kt`), seeders (`**/*DbSeeder.kt`),
  `bazel/checks/test_source_granularity_exclusions.txt`.

## Procedure (for EACH item)

1. Read the integration test file fully (for files > 1000 lines, read setup + the affected tests fully and skim the rest).
   Read its last commits (`git -C {MIRROR} log -3 --format='%cs %s' -- <path>`). If a recent commit moved part of it to
   component or unit tests and left this file, read that commit and say why the file was left. If it was kept on purpose
   as the one integration test for its entry point, reject with action `keep_integration`. If it was part one of several,
   say so and plan the rest.
2. Read the SUT's production class (constructor, the methods exercised) and note its injected dependencies. Identify any
   collaborator that is `internal` in another module or would drag a large graph in. Then decide whether the honest plan
   needs production code, and count it in `prod_change_lines`: a narrow public module for a binding the test should
   resolve (instead of a direct `@Provides` call), a visibility change for an `internal` real implementation, deleting a
   metric that no monitor or recent query uses (instead of re-testing it, with `needs_owner_signoff`), or a resettable
   cache for a singleton that caches database rows.
3. Depending on the action:
   - **convert_component / extract_unit / split_keep_mvic**: find the closest existing component test in the same module/
     package to copy the setup pattern from (name it). If that test has the same SUT and the same rule, add the ported
     cases to it (rename it if the name becomes too narrow) and set `fold_into`; do not fork a new class, unless the merged
     class would exceed about 1,000 lines, or the package keeps one class per feature. List the concrete
     rule setup (`withClassUnderTest(...)`, `withEntities(...)`, modules/fakes to add), the seeders to use (verify each
     exists: path), any seeder param that must be added, and which (if any) integration test must remain and why. If the
     destination target is `kt_jvm_backend_mysql_component_test_faire`, the rule must call `.withMySql()`; list any
     class already in that target that runs on H2. Check whether assertions depend on production-computed money/time
     values that would need the real calculator.
     - If a reviewer may ask for X, and X costs under about 100 lines or one visibility or module change in production
       code, X is the plan: put it in the recipe and say so in `risks`. Keep "a reviewer may ask X" only for an X you
       rejected, with the reason.
     - For each collaborator on the tested path, choose the double in this order and say which you chose: (1) the real
       implementation; if it is `internal` to another module, a public module that exposes its binding (count it in
       `prod_change_lines`, kind `visibility`; precedents: `SuncoGsonModule` in faire/backend#305839,
       `UserMilestonesModule` in faire/backend#306661); (2) a shared `Stub*`, `Fake*`, `Noop*` or `Test*` module from
       testFixtures (`rg` for one before writing any double); (3) `mockk`, last. Mock the out-of-process seam (a gRPC or
       HTTP client, Dynamo, S3), never an in-repo wrapper around it.
     - Injector caching is on by default, so every stateful fake the rule installs must reset between methods. Use the
       resettable module that the monolith rule or `BackendDbInfraTestModule` installs (for example `TestAmazonS3Module`,
       not `AmazonS3DevelopmentModule`), and never copy a `*DevelopmentModule` fake from a template. If two or more
       cases share a fake, a cache or a singleton, end the recipe with
       `bazel test <target> --runs_per_test=5 --nocache_test_results --test_env=FAIRE_FORCE_MAX_ATTEMPTS=1`. PR CI keeps
       the retry shim on for a `git mv` conversion, so it hides leaks between cases. An assertion on shared, sorted
       output must assert the exact set.
     - `withClassUnderTest(...)`, entity auto-discovery and `withAdditionalDependencies(...)` need service-deps KSP
       metadata. Read `service_deps` in the SUT's main BUILD and in each extra class's target. If it is off, list the
       entities with `withEntities(...)` and let Guice build helper classes just in time.
     - When the recipe copies a template's rule, copy its `@Before` state too (audience profiles, Dynamo table
       creation, settings writes) and name those lines. When modules come from two templates, check that no binding is
       declared twice. Before telling the author to copy a scope or setup block, `rg` for other copies; if there are
       more than three, name the shared helper or propose one in `new_fixtures`. Name a new class after its scenario
       when the SUT has other behaviour, and set explicitly any fixture value a case depends on.
   - **delete_redundant_whole / delete_redundant_partial**: for EVERY test to be deleted, open the claimed covering
     test(s) and verify they exercise the same SUT path with equivalent setup and assert the same outcome. Produce the
     map `deleted test -> covering Class#method (source set)`. If any case is not really covered, drop it from the
     deletion set or downgrade the action.
   - **delete_obsolete**: show why the code/test is obsolete (e.g. one-off backfill: creation date via
     `git -C {MIRROR} log --diff-filter=A --format=%cs -- <prod file>`, references, feature flags fully rolled out).
     Deleting production code (e.g. the backfill class) is part of the PR; count it in `prod_change_lines` with kind
     `dead_code_deletion`. Set `needs_owner_signoff: true`.
4. Assertions that cannot fail. For every case you move or delete, check whether it can fail as written: an internal
   default (e.g. a 127.0.0.1 request that short-circuits an IP check), a default setting, a tautology (`x == x`), a job that
   is never published, a handler that never runs, an AssertJ matcher bound to the wrong overload (`isNotIn(map)` treats
   the map as one element). List each in `vacuous_assertions`. For a moved case, give the exact fix
   in this PR. For a deleted case, name the production behavior it was meant to check and the `Class#method` that covers
   that behavior now, or add a case that can fail. Never write "carry it over unchanged". Check the class's other cases
   for the same pattern.
5. Build checks. For every BUILD change the recipe needs, record it in `bazel_changes` with exact labels:
   - If the PR removes a `*Test.kt` from a package whose BUILD has `auto_expand = True` and an explicit
     `auto_expand_groups`, prescribe the final value: the number of files left after every planned or in-flight removal
     in that package. Groups may be fewer than files, never more, so identical edits from parallel PRs stay correct.
     Removing a file also changes which classes share a shard, so the recipe runs the rest of the package once.
   - A new test source must sit next to its own `BUILD.bazel`. If the destination directory has none, the recipe creates
     a package-local target (budget 45–70 lines), even when a parent target globs `**/*.kt`; only files listed in
     `bazel/checks/test_source_granularity_exclusions.txt` are exempt.
   - A direct dependency from a backend test target on `brands_database` or a `*-migrating*` target passes the dependency
     linter only if `tools/dependency_linter/config.bzl` allows it: a `SHARED_PROJECTS` root (such as
     `//orders/orders-migrating`), or an `EXCLUSIONS` key that is the consumer's target or a package prefix of it (such as
     `//backend/backend-brand-sla`) and lists that dependency. Otherwise name the non-migrating target that exports the
     type, or, if none does, add the `EXCLUSIONS` entry as a `bazel_changes` item and say why.
   - Before removing a dependency from a shared testFixtures target (e.g. `backend_test`), `rg` for packages that use its
     symbols and only reach it indirectly; keep it or add it to those packages.
   - List the full strict deps for every symbol the recipe's own snippets use: rule modules, seeders and fixtures,
     settings objects and `SettingsMutator`, proto messages, `TestClock`, and Guice and misk types. Resolve each symbol
     to the target that defines it (`rg -l "class X|object X|message X"`, then the nearest BUILD), not to an alias or a
     sibling jar. Write each entry as `label (Symbol, Symbol)` so the author can check it.
   - For every `new_fixtures` item, search main at {MAIN_SHA} and the in-flight list for an equivalent helper, seeder or
     parameter. If another row in this batch, or an open PR, adds the same fixture, shares a BUILD target or edits the
     same counter, read its current diff and name one owner: "this PR adds `X`; rows N and M stack on it", or "stack this
     PR on row N". Say what that PR's new runtime deps change for this test's auto-resolver. "Whichever lands first" does
     not work when agents open the PRs in parallel.

## Output

For each item, record `action`, `cases`, `kept`, `why`, `template`, `fold_into`, `redundancy`,
`prod_change_lines`, `vacuous_assertions`, `bazel_changes`, `new_fixtures`, `needs_owner_signoff`
and `risks`.
