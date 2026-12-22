# PR #339354: [FBF-345606] Add TokenNamedPublishableEntityBackfill for named event backfills

- **URL**: https://github.com/Faire/backend/pull/339354
- **State**: OPEN (Draft)
- **Branch**: `hanyu.yao/fbf-345606-token-named-publishable-entity-backfill` -> `hanyu.yao/fbf-345606-named-backfill-filter-registry` (HEAD `0ac2f5152b5d`)
- **Author**: hanyuy-faire
- **Updated**: 2026-12-21T06:12:39Z
- **Changed files (7, fetched full snapshots: 7)**:
  - `core/core-events/src/componentTest/kotlin/com/faire/core/event/BUILD.bazel` (+3/-0)
  - `core/core-events/src/componentTest/kotlin/com/faire/core/event/TokenNamedPublishableEntityBackfillTest.kt` (+496/-0)
  - `core/core-events/src/componentTest/resources/db/migration/v0001__test.sqm` (+12/-0)
  - `core/core-events/src/main/kotlin/com/faire/core/event/PublishableEntityBackfillModule.kt` (+1/-0)
  - `core/core-events/src/main/kotlin/com/faire/core/event/TokenNamedPublishableEntityBackfill.kt` (+172/-0)
  - `core/core-events/src/testFixtures/kotlin/com/faire/core/event/DbTestCustomIdTokenPublishableEntity.kt` (+57/-0)
  - `core/core-persistence/src/main/kotlin/com/faire/persistence/entity_backfill/YawnKeyedBackfill.kt` (+4/-2)

## Description

<!-- CURSOR_AGENT_PR_BODY_BEGIN -->
- **Linear:** Part of FBF-345606
- **Eng Design:** [Named Filtered Event Backfill RPC Design Sketch](https://app.notion.com/p/4312efb5c25a80669745eee868634206)

### Why

Cross-service event backfills need a single reusable Backfila backfill that executes source-service-registered Yawn filters over token-keyed entities without exposing arbitrary SQL strings or duplicating backfill boilerplate per table. Running on replica reads with dynamic primary-key derivation and validated typed parameters lets services target specific entity slices safely and skip unwanted downstream consumers during replication backfills. A follow-up PR will expose the `StartNamedEntityBackfill` control-plane RPC that triggers this backfill on behalf of calling services.
<!-- CURSOR_AGENT_PR_BODY_END -->

<div><a href="https://cursor.com/agents/bc-cdae065b-8f75-5177-94b7-31a3af54af0e?cursor_ref=pr_footer&cursor_cta=open_in_web"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-web-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-web-light.png"><img alt="Open in Web" width="114" height="28" src="https://cursor.com/assets/images/open-in-web-dark.png"></picture></a>&nbsp;<a href="https://cursor.com/background-agent?bcId=bc-cdae065b-8f75-5177-94b7-31a3af54af0e&cursor_ref=pr_footer&cursor_cta=open_in_cursor"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-cursor-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-cursor-light.png"><img alt="Open in Cursor" width="131" height="28" src="https://cursor.com/assets/images/open-in-cursor-dark.png"></picture></a>&nbsp;</div>



## Issue Comments (2)

### linear-code (2026-12-11T01:12:35Z)

<!-- linear-linkback -->
<details>
<summary><a href="https://linear.app/faire/issue/FBF-345606/m11a-core-events-misk-core-add-generic-named-filtered-event-backfill">FBF-345606 M1.1a: [core-events / misk-core] Add generic named filtered event backfill platform &amp; RPC</a></summary>
<p>

**Design Sketch:** [M1.1 Named Filtered Event Backfill RPC (core-events + Backfila)](<https://app.notion.com/p/4312efb5c25a80669745eee868634206>)

### Scope (Phase 1 Platform PR Stack)

* **PR 1a (**`backfila/client`**):** Add `open fun primaryKeyHibernateName(config)` overload on `Backfill` and pass `config` through `BackfillOperator` / `PartitionProvider` so one backfill supports dynamic token PKs (`token` / `productOptionToken`).
* **PR 1b (**`core-events`**):** Public `NamedEventBackfillFilter<E, Pkey, M>` interface (auto PK derivation from `entityClass`, Wire JSON decode + Faire proto validator, source-owned default tuning) + empty Guice `MapBinder` registry + `PublishableEntityEventSubmitter.excludedConsumerNames` passthrough.
* **PR 2 (**`core-events`**):** Public `TokenNamedPublishableEntityBackfill` (using standard `UnshardedPartitionProvider(transactor, useReplica = true)` + `backfillCriteria` + `loadBatch` + `DirectEventPublisher` with `excludedConsumerNames`).
* **PR 3 (**`misk-core` **+** `event_backfill_service.proto`**):** Add `StartNamedEntityBackfill` RPC on `service EventBackfill` handled by a separate `StartNamedEntityBackfillAction` (`@AnyServiceAccess`, `@LogRequest`, target resolved from `ActionScoped<MiskCaller?>` → `<caller>-worker`, fail-fast validation, starts Backfila via `BackfilaManagementClient`).
</p>
</details>
<!-- linear-review-link -->
<p><a href="https://linear.app/faire/review/fbf-345606-add-tokennamedpublishableentitybackfill-for-named-event-0287d4dd9adb?openGuide=true">Review in Linear</a></p>


### faire-github-actions (2026-12-21T06:12:38Z)

This pull request has been automatically marked as stale due to inactivity. It will be closed if no further activity occurs.

## Reviews (0)

## Inline Review Comments (0)
