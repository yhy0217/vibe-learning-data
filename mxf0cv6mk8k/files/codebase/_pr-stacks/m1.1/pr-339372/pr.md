# PR #339372: [FBF-345606] Add StartNamedEntityBackfill RPC and StartNamedEntityBackfillAction

- **URL**: https://github.com/Faire/backend/pull/339372
- **State**: OPEN (Draft)
- **Branch**: `hanyu.yao/fbf-345606-start-named-entity-backfill-rpc` -> `hanyu.yao/fbf-345606-token-named-publishable-entity-backfill` (HEAD `8c1212f400c2`)
- **Author**: hanyuy-faire
- **Updated**: 2026-12-21T06:12:41Z
- **Changed files (9, fetched full snapshots: 9)**:
  - `core/core-events/core-events-e2e/src/componentTest/kotlin/com/faire/core/event/e2e/publishing/RealE2EEventServiceEventPublisherTest.kt` (+6/-0)
  - `core/core-events/src/testFixtures/kotlin/com/faire/core/event/FakeEventBackfillClientFactory.kt` (+11/-0)
  - `infra-checker/src/test/kotlin/com/faire/eng/infra/ServiceBindingTest.kt` (+1/-0)
  - `misk-core/src/integrationTest/kotlin/com/faire/misk/event/BUILD.bazel` (+4/-0)
  - `misk-core/src/integrationTest/kotlin/com/faire/misk/event/StartNamedEntityBackfillActionTest.kt` (+379/-0)
  - `misk-core/src/main/kotlin/BUILD.bazel` (+2/-0)
  - `misk-core/src/main/kotlin/com/faire/misk/FaireMiskServiceModule.kt` (+4/-0)
  - `misk-core/src/main/kotlin/com/faire/misk/event/StartNamedEntityBackfillAction.kt` (+83/-0)
  - `protos/src/main/proto/faire/event/event_backfill_service.proto` (+17/-0)

## Description

<!-- CURSOR_AGENT_PR_BODY_BEGIN -->
- **Linear:** FBF-345606
- **Eng Design:** [M1.1 Named Filtered Event Backfill RPC](https://app.notion.com/p/4312efb5c25a80669745eee868634206)

### Why

Downstream services such as `shipping` need a self-service control-plane RPC to trigger filtered entity event backfills on source services (like `catalogs`) without manual Backfila UI runs or exposing arbitrary cross-service targeting. Adding `StartNamedEntityBackfill` to `EventBackfill` lets callers reuse `EventBackfillClientFactory` while resolving the target service strictly from Linkerd-authenticated `MiskCaller` identity, failing fast on unknown filters or invalid parameters before kicking off a Backfila run with source-owned tuning.

Part of FBF-345606
<!-- CURSOR_AGENT_PR_BODY_END -->

<div><a href="https://cursor.com/agents/bc-6e556e01-171c-592c-898f-aad64c8ce24d?cursor_ref=pr_footer&cursor_cta=open_in_web"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-web-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-web-light.png"><img alt="Open in Web" width="114" height="28" src="https://cursor.com/assets/images/open-in-web-dark.png"></picture></a>&nbsp;<a href="https://cursor.com/background-agent?bcId=bc-6e556e01-171c-592c-898f-aad64c8ce24d&cursor_ref=pr_footer&cursor_cta=open_in_cursor"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-cursor-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-cursor-light.png"><img alt="Open in Cursor" width="131" height="28" src="https://cursor.com/assets/images/open-in-cursor-dark.png"></picture></a>&nbsp;</div>



## Issue Comments (2)

### linear-code (2026-12-11T01:36:12Z)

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
<p><a href="https://linear.app/faire/review/fbf-345606-add-startnamedentitybackfill-rpc-and-4c7696bff2ac?openGuide=true">Review in Linear</a></p>


### faire-github-actions (2026-12-21T06:12:40Z)

This pull request has been automatically marked as stale due to inactivity. It will be closed if no further activity occurs.

## Reviews (0)

## Inline Review Comments (0)
