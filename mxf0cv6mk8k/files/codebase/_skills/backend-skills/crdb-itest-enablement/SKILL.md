---
name: crdb-itest-enablement
description: >
  Enable CockroachDB integration tests for a package: add a `_crdb` Bazel target, triage
  CRDB-only failures, hold back the rest. Use for dual-DB itests during service extraction.
paths:
  - shipping/src/integrationTest/**/BUILD.bazel
  - catalogs/**/src/integrationTest/**/BUILD.bazel
  - shipping/integration_test.bzl
metadata:
  product_area: SHIPPING
  id: 11f661db-ebb4-40e4-a56c-225933fc8739
  version: 5
---

# Enable CRDB integration tests

Use this for a service that runs its integration tests against both MySQL and CRDB during
an extraction. One run enables one package (or a few sibling packages) and opens one draft
PR against `main`. The MySQL target is never edited. Every class in the package either runs
on the new `_crdb` target or is excluded with a BUILD comment saying why.

## 1. Add the `_crdb` target

For each MySQL `kt_jvm_test_faire` in the package, add a sibling named `<mysql name>_crdb`:

- `env` with the service's CRDB switch (for example `{"FAIRE_TEST_DB": "CRDB"}`).
- `sidecars = ["mysql", "cockroachdb"]`. Keep MySQL: the dual-DB router still opens it.
- `auto_expand = False` and `select_classes_from_srcs = True`. `auto_expand` names
  targets after files and ignores `name`, so it cannot carry the `_crdb` suffix.
- An explicit `package`, even when the MySQL `auto_expand` target omits it.
- `srcs = glob(["**/*.kt"], exclude = [...])`. Opt-out, so new tests are picked up.
  Explicit class lists are not accepted.
- Copy `associates`, `jvm_flags`, `runtime_deps`, `deps`, and `timeout` from the MySQL
  target. If the MySQL target uses `args = ["--select-package=..."]` instead of
  `auto_expand`, drop `args` and use `package`.

BUILD comments:

- The service's first `_crdb` target carries the full explanation. Every later `_crdb`
  target gets a two-line pointer to it, plus at most one `# Held back: <Class> (<reason>)`
  line per class or group.
- A package with no `_crdb` target gets a one- or two-line
  `# No CRDB counterpart: <reason>` comment where the target would go. This includes
  packages where every class is held back.
- State the current reason only. Keep fix history (what was tried, which PR fixed what)
  in the PR description.

BUILD gotchas:

- If the package has a detekt target with the same `**/*.kt` glob, put excludes on the
  `_crdb` target, not the detekt one.
- A parent-package glob only covers files no subfolder BUILD claims. Check for stray
  `.kt` files (non-test helpers such as fake clients) and exclude them.
- Per-class `auto_expand` MySQL targets may carry deps the combined target needs. Add a
  dep when the compile fails or strict-deps warns.
- Never rename an existing `_crdb` target; that breaks Datadog test history. Change only
  its `exclude` list.
- `buildozer` is not installed and `trunk` is only on PATH inside the commit hook. Edit
  BUILD files by hand; the hook formats them.

## 2. Run and triage

Run the target with the `run-bazel` skill (on cloud agents:
`bazel test //pkg:target_crdb --config=faire_remote_executor`). Full stack traces are in
the target's `test.xml`, not `test.log`.

Fix each failure in the test when it is a test problem. Exclude only when the cause is
outside the test. Do not use `assumeFalse`, do not route a test only to make it pass (see
"Test-side routing"), do not widen a CRDB table with monolith columns, and do not override
`DatabaseSelectorConfig`.

### Routing-key probe hits MySQL

Symptom: a `Table '<db>_test.<table>' doesn't exist` error from a routing-key probe
(a query run under `RoutingKeyProbeMarkerConfig`), sometimes only from
`MySqlUnindexedQueryChecker` in `afterEach`.

This applies when the service resolves routing keys with a dual-DB resolver that probes
CRDB first and falls back to MySQL. Before treating the error as a CRDB miss, confirm the
CRDB probe is enabled in tests and the table it queries exists in the CRDB schema. If the
table is missing, it is a schema gap: hold the class back. Otherwise, find the column or
relation the resolver keys on, then:

- **Seeding gap: fix the seeding.** The test's CRDB row is missing, or it lacks a usable
  value in that key column (null, or a value the resolver filters out). Seed the row with
  a real key.
- **Deliberate miss: opt in to the probe-only transactor, and call it a CRDB miss in the
  PR.** The resolver cannot return a key by design: the token does not exist (a not-found
  test), or one lookup value maps to several keys and the resolver will not pick one. Opt
  in with `TestTransactorRouterModule(testMode = DatabaseType.CRDB, stubTransactor =
ProbeOnlyTransactor::class)` through the service's existing switch; if it has none, add
  the wiring in a separate PR or hold the class back.

The probe-only transactor does not fix an ordinary (non-probe) read that falls to MySQL.
That is a production routing gap: exclude the class.

### Routing-specific tests

A test that flips a setting off to assert MySQL routing cannot pass in CRDB
mode. Remove that test method and any setup only it used; do not exclude the class. If
the class is left thin or was built around routing, rewrite it around the unit's own
happy and failure paths.

### Test-side routing

Test-side routing is allowed only to imitate the production ingress the test skips:

- A test that calls a service directly, with no production action around it, may call
  `migratingEntityRouter.route(<family config>, <token>)` in its action scope, exactly as
  that ingress would.
- A test that simulates a concurrent writer from inside the handler's action scope may
  wrap that single write in `migratingEntityRouter.withDatabaseRouting(<family config>,
<token>)`, with a comment saying it imitates the writer's own ingress routing.

Do not add routing to a test that already goes through a routed production action, and
do not use routing to work around a failure.

### Cross-service fixtures

Seed replicated tables through event-publishing test providers or `ServiceEventFixture`.
Do not `session.save` a replicated twin. If a table has no test provider yet, that
replication work is a separate PR; exclude the class here.

### Hold back

Exclude with a `# Held back: <Class> (<reason>)` line. The reason names the cause and,
when one exists, the Linear issue that owns it. Reasons:

- Schema gap: the CRDB table or column does not exist.
- Production routing gap: a non-probe read or write that never routes to CRDB.
- Dual-DB router that must query an unmigrated MySQL table, which Flyway does not create
  in CRDB mode.
- External vendor client: tests that call the real vendor (often `@Disabled`).

Classes in the glob that you were not asked about: keep them in if they pass and list them
separately in the PR.

## 3. Merge main and ship

- Branch from latest `origin/green`, lowercase name. Draft PR against `main`.
- When merging `origin/main` into the branch, re-check every `exclude` entry. A glob
  exclude for a renamed or moved file silently does nothing, so the renamed class starts
  running, and the old name lingers. Resolve BUILD conflicts by keeping main's targets and
  re-applying only your `_crdb` additions; re-run the target after the merge.
- Commit and push as separate shell calls. The pre-push hook blocks a chained
  `git commit && git push`.
- PR description: a short Why and What. List excluded classes with their reason and any
  probe-only opt-ins with the deliberate miss they cover.

## Done when

- The MySQL target is unchanged.
- The `_crdb` target ran green with `bazel test`. It carries the pointer comment, and
  every excluded class has a `# Held back:` line.
- No probe-only opt-in covers a seeding gap, and no class is excluded only because of a
  routing-specific test.
- After the latest `origin/main` merge, every `exclude` entry was re-checked and the
  target re-ran green.
- A draft PR is open against `main` with a Why/What description listing excluded classes
  and probe-only opt-ins.
