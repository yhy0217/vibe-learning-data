# Remove dual-database routing after moving onto the custom CRDB transactor

Once entities are registered only on `@CrdbDefaultCustom` (see the `crdb-custom-transactor` feature guide in
`core-persistence-cockroachdb-custom-transactor`), routing no longer chooses a database for them: the default
transactor cannot load those entities at all. Routing calls, enforcement and routing-key resolvers only add code and
risk. This skill removes them as a stack of PRs.

Worked example: shipping fulfillment and ShipBob, in #333609 (enforcement), #334354 (resolvers), #334359 (routing
calls), #335725 (leftovers) and #336440 (test scaffolding).

## Scope

The scope is a list of `ServiceMigrationConfiguration` objects (migration families) whose routing is removed.
Confirm the list with the user before starting.

- **Entities in scope:** every `MigratingEntity` whose `configuration` is in the list.
- **Code in scope:** code that routes by a configuration in the list, or that reads or writes an entity in scope.
- A configuration also used by entities outside the move (in fulfillment, the Main shipping family) is not in
  scope: its settings stay. Entities of that configuration that did move get the entity-level override in step 1.

## Prerequisites

- Every entity in scope is registered on `@CrdbDefaultCustom`, and code in scope injects only
  `@CrdbDefaultCustom Transactor`. Allowed exceptions:
  - `CerGerPublishableEntity` entities, registered as `gerEntities` so the CerGer consumer can query them through
    the default transactor.
  - Other entities also registered on the default transactor, for example an entity replicated and used by code of
    other configurations. List each one, flag it to the user and confirm before continuing.
- The rollout for each configuration in scope is 100% CRDB in staging and production. If `rolloutPhase` is not null,
  it must be set to CLEAN_UP. Stop and ask if not.

## What stays

Do not remove these while MySQL replication must keep running: the `MigratingEntity` markers, the configurations
(GER reads `gerMode` and the job type from them), the GER installs and `*_GER_MODE` config keys, the MySQL tables
and their schema suppressions. Settings of configurations outside the scope also stay. Framework fixtures, such as
`CrdbOnlyRoutingKeyResolver` in core, also stay.

## PR shape

- **Logic PRs** (steps 1, 2, 5, and any restoration or behavior change): small batches of related changes, each
  reviewable by a human in one sitting. Explain the behavior change in the PR body.
- **Mechanical PRs** (steps 3 and 4): large, no behavior change, so a reviewer can skim. If a mechanical PR needs
  anything beyond deleting routing and inlining its block (for example moving code to satisfy detekt, merging
  transactions, or changing what a method returns), move that change into a small PR below it in the stack.
- Stack the PRs with the `gh-stack` skill, each based on the one below, all targeting `main`. Do not land step 1 in
  the same deploy as step 3: merge and deploy step 1 on its own first, so reverting it still restores enforcement
  while the routing calls exist.

## Steps

### 1. Turn off enforcement and shadow reads (logic, small)

- For each configuration in scope, make `writeEnforcementEnabled` return false, drop the `readEnforcementEnabled`,
  `readEnforcementRecordsAsError`, `writeEnforcementThrowsOnViolation` and `enableShadowReads` overrides (base
  defaults are false), and delete their settings using the `faire-settings-backend` skill (see "Cleanup and override
  gates"). Check live and manual overrides first.
- For a moved entity whose configuration is not in scope, keep the configuration's settings and add an entity-level
  `writeEnforcementEnabled(settings) = false` override. Without it, removing routing makes every write fail
  enforcement.
- Keep `checkTargetDatabase` (abstract); it is never called while enforcement is off.

### 2. Replace routing-key resolvers (logic, small)

- For each resolver in scope (usually a `DualDatabaseRoutingKeyResolver` or `CrdbOnlyRoutingKeyResolver`
  subclass), check every caller:
  - The resolved value is used as data: replace the resolver with the same query on `@CrdbDefaultCustom`.
  - The resolved value only fed routing: delete the lookup together with that routing call.
- Delete the resolver classes. Review each changed caller as a behavior change, especially lookups that also acted
  as existence checks.

### 3. Remove the routing calls (mechanical, large)

- Find them with `rg -n "MigratingEntityRouter|BucketedMigratingEntityRouter|withDatabaseRouting|withUnkeyedDatabaseRoute|mapEachRoutedBucket|forEachRoutedBucket|ActionScopeManager" <paths>`,
  then remove the calls that route by a configuration in scope or that only protect moved entities.
- Inline each block's body; blocks often return values, so never just delete them. Drop the router and
  `ActionScopeManager` injections, and the router mocks and `withDatabaseRouting` stubs in unit tests.
- Every transaction a routed block opens, directly or through collaborators, must use `@CrdbDefaultCustom`. Removing
  the routing sends anything on the unqualified `Transactor` or `RoutingTransactor` (the service's router) to the
  service default database.
  - Code in scope is covered by the prerequisite. Confirm the package is in `crdbDefaultCustomPaths` and has a
    `TransactorQualifierMismatchFinder` test; if not, run the finder on the package first.
  - For collaborators outside the scope, trace the calls the block makes into them and check whether any injects an
    unqualified `Transactor` or `RoutingTransactor`. Stop and ask if one does.
- Leave routing-key probe and rollout settings that configurations outside the scope still read.

### 4. Remove test scaffolding (mechanical)

- Remove `DatabaseSelectorModule()` installs, router seeding and routing-only assertions from tests in scope, and
  the now-unused `core_persistence_database_selector` Bazel deps.
- Prove it by running every component test in the affected packages, for example
  `bazel test //<package>/src/componentTest/kotlin/<path>/... --config=faire_remote_executor`.

### 5. Optional follow-ups (logic, small batches)

- Restore code shapes that existed only for routing, such as transactions split so each could route by a
  different key, or parameters threaded through to avoid a routed read. Compare with the code before routing was
  added (`git log -G 'MigratingEntityRouter|withDatabaseRouting'`), keeping `@CrdbDefaultCustom`.
- Delete tests that only assert routing behavior.

## Done when

- The search from step 3 finds no routing by a configuration in scope in main or test code.
- No test in scope installs `DatabaseSelectorModule`.
- Replication tests (for example the service's GER wiring test) still pass.
