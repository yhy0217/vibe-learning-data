# PR #339350: [FBF-345606] Add named event backfill filter registry and params decoder

- **URL**: https://github.com/Faire/backend/pull/339350
- **State**: OPEN (Draft)
- **Branch**: `hanyu.yao/fbf-345606-named-backfill-filter-registry` -> `hanyu.yao/fbf-345606-backfila-config-pk-hibernate-name` (HEAD `2a58c46f2895`)
- **Author**: hanyuy-faire
- **Updated**: 2026-12-21T06:12:37Z
- **Changed files (12, fetched full snapshots: 12)**:
  - `core/core-events/src/componentTest/kotlin/com/faire/core/event/BUILD.bazel` (+1/-0)
  - `core/core-events/src/componentTest/kotlin/com/faire/core/event/NamedEventBackfillFilterModuleTest.kt` (+68/-0)
  - `core/core-events/src/main/kotlin/BUILD.bazel` (+4/-1)
  - `core/core-events/src/main/kotlin/com/faire/core/event/NamedEventBackfillFilter.kt` (+191/-0)
  - `core/core-events/src/main/kotlin/com/faire/core/event/NamedEventBackfillFilterModule.kt` (+40/-0)
  - `core/core-events/src/main/kotlin/com/faire/core/event/NamedEventBackfillFilterParamsDecoder.kt` (+85/-0)
  - `core/core-events/src/main/kotlin/com/faire/core/event/PublishableEntityBackfillModule.kt` (+1/-0)
  - `core/core-events/src/main/kotlin/com/faire/core/event/PublishableEntityEventSubmitter.kt` (+11/-2)
  - `core/core-events/src/test/kotlin/com/faire/core/event/BUILD.bazel` (+8/-0)
  - `core/core-events/src/test/kotlin/com/faire/core/event/NamedEventBackfillFilterParamsDecoderTest.kt` (+139/-0)
  - `core/core-events/src/test/kotlin/com/faire/core/event/NamedEventBackfillFilterTest.kt` (+248/-0)
  - `core/core-events/src/test/kotlin/com/faire/core/event/PublishableEntityEventSubmitterTest.kt` (+146/-0)

## Description

<!-- CURSOR_AGENT_PR_BODY_BEGIN -->
- **Linear:** FBF-345606
- **Eng Design:** [Named Filtered Event Backfill RPC](https://app.notion.com/p/4312efb5c25a80669745eee868634206)

### Why

Source services need a type-safe way to register indexed Yawn filters and validate caller-supplied proto parameters before starting a named entity event backfill, while letting callers exclude specific downstream consumers during targeted backfills. This lays down the filter contract, empty Guice registry module, Wire JSON + proto validation helper, and consumer-exclusion passthrough in `core-events` so follow-up PRs can wire the Backfila backfill and control-plane RPC on top without dragging Yawn or Hibernate into `core-events-api`.

Part of FBF-345606
<!-- CURSOR_AGENT_PR_BODY_END -->

<div><a href="https://cursor.com/agents/bc-fda78637-b0f1-54de-8dab-b847ba168a4d?cursor_ref=pr_footer&cursor_cta=open_in_web"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-web-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-web-light.png"><img alt="Open in Web" width="114" height="28" src="https://cursor.com/assets/images/open-in-web-dark.png"></picture></a>&nbsp;<a href="https://cursor.com/background-agent?bcId=bc-fda78637-b0f1-54de-8dab-b847ba168a4d&cursor_ref=pr_footer&cursor_cta=open_in_cursor"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-cursor-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-cursor-light.png"><img alt="Open in Cursor" width="131" height="28" src="https://cursor.com/assets/images/open-in-cursor-dark.png"></picture></a>&nbsp;</div>



## Issue Comments (2)

### linear-code (2026-12-11T00:51:16Z)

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
<p><a href="https://linear.app/faire/review/fbf-345606-add-named-event-backfill-filter-registry-and-params-decoder-37647f35b5f7?openGuide=true">Review in Linear</a></p>


### faire-github-actions (2026-12-21T06:12:36Z)

This pull request has been automatically marked as stale due to inactivity. It will be closed if no further activity occurs.

## Reviews (0)

## Inline Review Comments (0)
