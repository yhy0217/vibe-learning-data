# PR #339344: [FBF-345606] Support config-aware primaryKeyHibernateName on Backfill

- **URL**: https://github.com/Faire/backend/pull/339344
- **State**: OPEN (Draft)
- **Branch**: `hanyu.yao/fbf-345606-backfila-config-pk-hibernate-name` -> `main` (HEAD `609180565bfe`)
- **Author**: hanyuy-faire
- **Updated**: 2026-12-21T06:12:35Z
- **Changed files (7, fetched full snapshots: 7)**:
  - `backfila/client/src/integrationTest/kotlin/com/faire/backfila/client/BUILD.bazel` (+1/-0)
  - `backfila/client/src/integrationTest/kotlin/com/faire/backfila/client/internal/BackfillOperatorTest.kt` (+24/-0)
  - `backfila/client/src/integrationTest/kotlin/com/faire/backfila/client/internal/SimpleBackfillOperatorTest.kt` (+102/-0)
  - `backfila/client/src/main/kotlin/com/faire/backfila/client/Backfill.kt` (+6/-0)
  - `backfila/client/src/main/kotlin/com/faire/backfila/client/PartitionProvider.kt` (+3/-2)
  - `backfila/client/src/main/kotlin/com/faire/backfila/client/internal/BackfillOperator.kt` (+5/-4)
  - `backfila/client/src/main/kotlin/detekt-baseline.xml` (+1/-1)

## Description

<!-- CURSOR_AGENT_PR_BODY_BEGIN -->
- **Eng Design:** [Named Filtered Event Backfill RPC](https://app.notion.com/p/4312efb5c25a80669745eee868634206)

Generic backfills that dynamically select an entity type from run parameters already support a config-aware SQL primary key column name, but Hibernate range and batch queries still read a fixed parameterless property name. Allowing the Hibernate primary key property to be resolved from backfill configuration lets a single reusable backfill class iterate over entities with different token primary key property names (such as `token` vs. `productOptionToken`).

Part of FBF-345606
<!-- CURSOR_AGENT_PR_BODY_END -->

<div><a href="https://cursor.com/agents/bc-b315ea0d-41eb-5307-bb40-79140988f719?cursor_ref=pr_footer&cursor_cta=open_in_web"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-web-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-web-light.png"><img alt="Open in Web" width="114" height="28" src="https://cursor.com/assets/images/open-in-web-dark.png"></picture></a>&nbsp;<a href="https://cursor.com/background-agent?bcId=bc-b315ea0d-41eb-5307-bb40-79140988f719&cursor_ref=pr_footer&cursor_cta=open_in_cursor"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-cursor-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-cursor-light.png"><img alt="Open in Cursor" width="131" height="28" src="https://cursor.com/assets/images/open-in-cursor-dark.png"></picture></a>&nbsp;</div>



## Issue Comments (3)

### trunk-io (2026-12-11T00:26:37Z)

<!-- Trunk Merge -->
Merging to `main` in this repository is managed by Trunk.

<!-- Start PR Submit Checkbox -->
- [ ] <!-- End PR Submit Checkbox -->To merge this pull request, check the box to the left or comment `/trunk merge` below.

After your PR is submitted to the merge queue, this comment will be automatically updated with its status. If the PR fails, failure details will also be posted here

### linear-code (2026-12-11T00:26:41Z)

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
<p><a href="https://linear.app/faire/review/fbf-345606-support-config-aware-primarykeyhibernatename-on-backfill-5bee78c131ef?openGuide=true">Review in Linear</a></p>


### faire-github-actions (2026-12-21T06:12:34Z)

This pull request has been automatically marked as stale due to inactivity. It will be closed if no further activity occurs.

## Reviews (0)

## Inline Review Comments (0)
