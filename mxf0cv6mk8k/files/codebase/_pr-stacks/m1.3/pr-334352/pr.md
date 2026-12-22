# PR #334352: [FBF-345538] Add fulfillment preferences replica event consumer

- **URL**: https://github.com/Faire/backend/pull/334352
- **State**: OPEN
- **Branch**: `hanyu.yao/fbf-345538-shipping-product-replica-consumers` -> `hanyu.yao/fbf-345538-product-option-variation-consumer-sync` (HEAD `70d29ceec492`)
- **Author**: hanyuy-faire
- **Updated**: 2026-12-22T17:17:31Z
- **Changed files (6, fetched full snapshots: 6)**:
  - `shipping/src/componentTest/kotlin/com/faire/shipments/event_consumers/BUILD.bazel` (+3/-0)
  - `shipping/src/componentTest/kotlin/com/faire/shipments/event_consumers/ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumerTest.kt` (+378/-0)
  - `shipping/src/main/kotlin/com/faire/shipments/event_consumers/ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer.kt` (+78/-0)
  - `shipping/src/main/kotlin/com/faire/shipping/persistence/DbShippingProductOptionFulfillmentBarcode.kt` (+38/-2)
  - `shipping/src/main/kotlin/com/faire/shipping/persistence/DbShippingProductOptionFulfillmentPreferences.kt` (+31/-0)
  - `shipping/src/main/kotlin/com/faire/shipping/persistence/ShippingProductReplicationModule.kt` (+10/-0)

## Description

<!-- CURSOR_AGENT_PR_BODY_BEGIN -->
- **Linear:** [FBF-345538](https://linear.app/faire/issue/FBF-345538/m13-shipping-add-dbshippingproduct-replicated-entities-fbf-brand)
- **Eng Design:** [Notion](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c)

### Why

Stacked on [#343570](https://github.com/Faire/backend/pull/343570). Shipping needs to replicate FBF brands' product option fulfillment preferences and barcodes into CRDB so ShipBob syncs can read barcode configuration locally without cross-service RPCs. Pre-filtering behind the default-off feature setting and Redis FBF brand cache drops non-FBF traffic before opening a transaction, while lazy batch-fetched barcode collections keep batch updates bounded.

Part of FBF-345538
<!-- CURSOR_AGENT_PR_BODY_END -->
<!-- CURSOR_PROJECT_WORKER_PR -->

---

Co-Authored-By: Hanyu Yao <hanyu.yao@faire.com>

<div><a href="https://cursor.com/agents/bc-9b6ccdc3-c43f-5f62-b5b1-740f9a8aca1f?cursor_ref=pr_footer&cursor_cta=open_in_web"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-web-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-web-light.png"><img alt="Open in Web" width="114" height="28" src="https://cursor.com/assets/images/open-in-web-dark.png"></picture></a>&nbsp;<a href="https://cursor.com/background-agent?bcId=bc-9b6ccdc3-c43f-5f62-b5b1-740f9a8aca1f&cursor_ref=pr_footer&cursor_cta=open_in_cursor"><picture><source media="(prefers-color-scheme: dark)" srcset="https://cursor.com/assets/images/open-in-cursor-dark.png"><source media="(prefers-color-scheme: light)" srcset="https://cursor.com/assets/images/open-in-cursor-light.png"><img alt="Open in Cursor" width="131" height="28" src="https://cursor.com/assets/images/open-in-cursor-dark.png"></picture></a>&nbsp;</div>

## Issue Comments (8)

### linear-code (2026-12-03T03:38:17Z)

<!-- linear-linkback -->
<details>
<summary><a href="https://linear.app/faire/issue/FBF-345538/m13-shipping-add-dbshippingproduct-replicated-entities-fbf-brand">FBF-345538 M1.3: [shipping] Add DbShippingProduct* replicated entities, FBF brand filter &amp; event consumers</a></summary>
<p>

**Design doc:** [Product Replication to Shipping Eng Design Doc (Sec 3.1, 3.2 & 5)](<https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c>)
**Role in M1:** M1 stack PR 2 (blocked by `FBF-345537`, prerequisite for `M1.4`).

### Context

Implement the replicated Hibernate entities and Kafka batch consumers in `shipping` with two-stage filtering so only FBF brands (\~240 brands out of \~100k+) with material field changes trigger CRDB writes.

### Scope

* Add `DbShippingProduct`, `DbShippingProductOption`, and `DbShippingProductOptionFulfillmentPreferences` (`DbReplicatedEntity`) and register them in `ShippingReplicatedTable`.
* Wire `BatchReplicatedEntityEventConsumer`s for all 3 entities with two-stage filtering:
  * **Gate 1 (**`shouldConsume`**):** Cached FBF brand check admitting any brand with a ShipBob credential row (following `shop-integration`'s `ProductEventConsumer` / `FaireBrandProductOptionEventConsumer`, with cache invalidation on credential creation and `@EndpointPriority(Priority.CRITICAL)`).
  * **Gate 2 (**`createOrUpdateExistingIfRelevant` **+** `hasRelevantChanges(event)`**):** Field-level material-change check (following `layout`'s `ProductEventConsumer` / `ProductOptionEventConsumer`) to skip CRDB writes on irrelevant edits (e.g., images, pricing).
* Add unit/component tests verifying brand filtering, cache invalidation, material-change gating, and idempotent upserts.
</p>
</details>
<!-- linear-review-link -->
<p><a href="https://linear.app/faire/review/add-crdb-only-product-replica-entities-and-gated-consumers-in-shipping-a5def99b96a7?openGuide=true">Review in Linear</a></p>


### github-actions (2026-12-04T16:06:55Z)

<!-- faire-header-check -->
### New `FAIRE-*` header detected

This PR adds the following header(s) starting with `FAIRE-`:

- `FAIRE-KUNDENSERVICE` (`backend/backend-users/backend-users-settings/src/main/kotlin/com/faire/settings/UserSetting.kt:54`)
- `FAIRE-SUPPORT` (`backend/backend-users/backend-users-settings/src/main/kotlin/com/faire/settings/UserSetting.kt:55`)
- `FAIRE-SUPPORTEN` (`backend/backend-users/backend-users-settings/src/main/kotlin/com/faire/settings/UserSetting.kt:65`)

`FAIRE-*` headers are treated as internal, so they must be **stripped from external requests at the ingress**.
The gateway uses an explicit list, not a prefix match. If any of these headers is used for internal trust, add it
(lowercase) to `earlyRequestHeaderModifier.remove` in
[`infra/terraform/modules/faire_ingress/gateway.tf`](https://github.com/Faire/platform-configs/blob/main/infra/terraform/modules/faire_ingress/gateway.tf)
in `Faire/platform-configs`, if it doesn't already exist there (this check doesn't verify that), and deploy that
change before this one.

If the header is only ever set by the ingress itself, or is never trusted, you can ignore this warning.


### trunk-io (2026-12-07T23:03:34Z)

<!-- Trunk Merge -->
Merging to `main` in this repository is managed by Trunk.

<!-- Start PR Submit Checkbox -->
- [ ] <!-- End PR Submit Checkbox -->To merge this pull request, check the box to the left or comment `/trunk merge` below.

After your PR is submitted to the merge queue, this comment will be automatically updated with its status. If the PR fails, failure details will also be posted here

### faire-review (2026-12-21T20:49:25Z)

🤖 *Faire Review (AI)*: No new issues found! There’s 1 open thread left before I can approve:

- [ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer.kt:104](https://github.com/Faire/backend/pull/334352#discussion_r5007086486 "shipping/src/main/kotlin/com/faire/shipments/event_consumers/ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer.kt")


<sub>Reviewed `0d7c15885f59`</sub>

[//]: # (faire-review-bot)
[//]: # (faire-review-blocked-external)
[//]: # (faire-review-reviewed-sha: 0d7c15885f59ce00964970e16943c78adc1024a9)
[//]: # (faire-review-reviewed-base-sha: e0f3cfb56ec591e69ca8ed93411a9c94da68ab3f)
[//]: # (faire-review-blocking: review:5007086486)

[//]: # (faire-review-sig:v1:ef7b251337e6f99443f416c5c4d8276ae11352aacc8d5e93350e27e9e5ec7691)


### faire-review (2026-12-21T23:35:47Z)

🤖 *Faire Review (AI)*: No new issues found! There’s 1 open thread left before I can approve:

- [ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer.kt](https://github.com/Faire/backend/pull/334352#discussion_r5008405335 "shipping/src/main/kotlin/com/faire/shipments/event_consumers/ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer.kt")


<sub>Reviewed `aca5838ceeb3`</sub>

[//]: # (faire-review-bot)
[//]: # (faire-review-blocked-external)
[//]: # (faire-review-reviewed-sha: aca5838ceeb3ab90c25c05d2df72582d18145919)
[//]: # (faire-review-reviewed-base-sha: 00ac9dfe54e1e064e4d419565116f92608ec1d72)
[//]: # (faire-review-blocking: review:5008405335)

[//]: # (faire-review-sig:v1:4cf4b7fb6de424c0e502e62dd67bd621111706915df5e3461ff8a6528d417797)


### faire-buildkite-pipelines (2026-12-22T17:12:50Z)

Dismissed 2 approval(s), kept 0 for commits in chain.

New commits pushed to PR require re-review per SOX compliance.

Commits requiring re-review: 70d29cee, 40166bf9, 1cbe99b5

<details>
<summary>Dismissal context (files, services, signatures)</summary>

**Files changed (8 file(s), +6 / -56)**

- `shipping/src/main/kotlin/com/faire/shipments/event_consumers/ShippingProductBatchReplicatedEntityEventConsumer.kt` (+0 / -2)
- `shipping/src/main/kotlin/com/faire/shipments/event_consumers/ShippingProductOptionBatchReplicatedEntityEventConsumer.kt` (+0 / -17)
- `shipping/src/main/kotlin/com/faire/shipments/event_consumers/ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer.kt` (+0 / -12)
- `shipping/src/main/kotlin/com/faire/shipping/persistence/DbShippingProductOption.kt` (+4 / -8)
- `shipping/src/main/kotlin/com/faire/shipping/persistence/DbShippingProductOptionFulfillmentBarcode.kt` (+0 / -4)
- `shipping/src/main/kotlin/com/faire/shipping/persistence/DbShippingProductOptionFulfillmentPreferences.kt` (+2 / -4)
- `shipping/src/main/kotlin/com/faire/shipping/persistence/DbShippingProductOptionPrice.kt` (+0 / -5)
- `shipping/src/main/kotlin/com/faire/shipping/persistence/DbShippingProductOptionVariation.kt` (+0 / -4)

**Impacted services from Bazel (1)**

- `shipping` (not exempt)

**Signature validation failures (2)**

- `70d29cee`: non_exempt_services_affected: shipping | commit_not_signed
- `40166bf9`: non_exempt_services_affected: shipping | commit_not_signed

</details>

[View changes requiring re-review](https://github.com/Faire/backend/compare/aca5838ceeb3ab90c25c05d2df72582d18145919...70d29ceec492e89113e49fac95974264ead762a7)

### faire-pr-bot-backend-app (2026-12-22T17:12:51Z)

/request-review ttzhou when the build passes

### faire-review (2026-12-22T17:13:28Z)

🤖 *Faire Review (AI)*: No new issues found! There’s 1 open thread left before I can approve:

- [DbShippingProductOptionFulfillmentPreferences.kt](https://github.com/Faire/backend/pull/334352#discussion_r5019755371 "shipping/src/main/kotlin/com/faire/shipping/persistence/DbShippingProductOptionFulfillmentPreferences.kt")


<sub>Reviewed `70d29ceec492`</sub>

[//]: # (faire-review-bot)
[//]: # (faire-review-blocked-external)
[//]: # (faire-review-reviewed-sha: 70d29ceec492e89113e49fac95974264ead762a7)
[//]: # (faire-review-reviewed-base-sha: 3ced090660c00ae0390cc8b18907e81340dfcbda)
[//]: # (faire-review-blocking: review:5019755371)

[//]: # (faire-review-sig:v1:f70928c67e021c4aaa2342436e45928298d8938619360d6be022cc3239fbfda6)


## Reviews (6)

### faire-review [COMMENTED] (2026-12-21T19:58:57Z)

🤖 *Faire Review (AI) — see inline findings below.*

*Was a comment helpful? React with 👍 or 👎, or reply with more context.*

[//]: # (faire-review-reviewed-base-sha: 74c1b25000a8d07af0d8da7b7c2fe6138123b8a1)

[//]: # (faire-review-complete: true)

[//]: # (faire-review-sig:v1:7a27325d5db5c3ca8eb99e173e78a03e1ed5b80555de4f3ea91d4c8c740cdac0)


### faire-review [DISMISSED] (2026-12-22T15:18:04Z)

🤖 *Faire Review (AI)*: Approved! Nothing left for me to flag.

[//]: # (faire-review-reviewed-base-sha: 928cade04f5baadaa159c95544c686fec6168d6c)

[//]: # (faire-review-sig:v1:b2d709ae4688daaf1d9a699eafad8bce23a5f88bbb75a5b2e403e226aa9fdcfe)


## Inline Review Comments (3)

### faire-review[bot] on `shipping/src/main/kotlin/com/faire/shipments/event_consumers/ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer.kt:104` (2026-12-21T19:58:57Z)

```diff
@@ -0,0 +1,108 @@
+package com.faire.shipments.event_consumers
+
+import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
+import com.faire.common.Token
+import com.faire.common.TokenType.PRODUCT_OPTION
+import com.faire.common.mapToSet
+import com.faire.core.event.BatchReplicatedEntityEventConsumer
+import com.faire.core.logging.TagProductArea
+import com.faire.core.logging.proto.ProductArea
+import com.faire.persistence.CrdbReadWrite
+import com.faire.persistence.ReadSession
+import com.faire.persistence.Transactor
+import com.faire.persistence.WriteSession
+import com.faire.persistence.createYawnCriteria
+import com.faire.settings.FulfillmentSetting.ENABLE_SHIPPING_PRODUCT_REPLICATION_261202
+import com.faire.settings.Settings
+import com.faire.shipping.fulfillment.persistence.cache.FbfBrandReplicationCache
+import com.faire.shipping.persistence.DbShippingProductOptionFulfillmentPreferences
+import com.faire.shipping.persistence.DbShippingProductOptionFulfillmentPreferencesTable
+import jakarta.inject.Inject
+import jakarta.inject.Singleton
+
+private const val FULFILLMENT_PREFERENCES_TXN_CHUNK_SIZE = 25
+
+/**
+ * Replicates FBF brands' `ProductOptionFulfillmentPreferencesEvent` stream into shipping's CRDB
+ * `product_option_fulfillment_preferences` table, keyed by `productOptionToken` and gated by a
+ * default-off kill switch, cached FBF brand membership, and field-level relevance checks.
+ */
+@Singleton
+@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
+internal class ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer @Inject constructor(
+    private val settings: Settings,
+    private val fbfBrandReplicationCache: FbfBrandReplicationCache,
+) : BatchReplicatedEntityEventConsumer<
+    DbShippingProductOptionFulfillmentPreferences,
+    ProductOptionFulfillmentPreferencesEvent,
+    Token<PRODUCT_OPTION>,
+    >() {
+    @Inject
+    @CrdbReadWrite
+    override lateinit var transactor: Transactor
+
+    override fun preFilter(
+        events: List<ProductOptionFulfillmentPreferencesEvent>,
+    ): List<ProductOptionFulfillmentPreferencesEvent> {
+        val brandTokens = events.mapToSet { it.brandToken }
+        if (brandTokens.isEmpty()) {
+            return listOf()
+        }
+
+        val enabledBrands = settings.batchRead(brandTokens, ENABLE_SHIPPING_PRODUCT_REPLICATION_261202)
+            .filterValues { it }
+            .keys
+        if (enabledBrands.isEmpty()) {
+            return listOf()
+        }
+
+        val fbfBrands = fbfBrandReplicationCache.filterFbfBrands(enabledBrands)
+        if (fbfBrands.isEmpty()) {
+            return listOf()
+        }
+
+        return events.filter { it.brandToken in fbfBrands }
+    }
+
+    override fun groupBatches(
+        events: Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentPreferencesEvent>,
+    ): Iterable<Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentPreferencesEvent>> {
+        return events.values
+            .sortedBy { it.productOptionToken.id }
+            .chunked(FULFILLMENT_PREFERENCES_TXN_CHUNK_SIZE) { chunk ->
+                chunk.associateBy { it.productOptionToken }
+            }
+    }
+
+    override fun toEntityKey(event: ProductOptionFulfillmentPreferencesEvent): Token<PRODUCT_OPTION> {
+        return event.productOptionToken
+    }
+
+    override fun getEntities(
+        session: ReadSession,
+        entityKeys: Collection<Token<PRODUCT_OPTION>>,
+    ): Map<Token<PRODUCT_OPTION>, DbShippingProductOptionFulfillmentPreferences> {
+        if (entityKeys.isEmpty()) return mapOf()
+
+        return session.createYawnCriteria(DbShippingProductOptionFulfillmentPreferencesTable) { prefs ->
+            addIn(prefs.productOptionToken, entityKeys)
+        }.list().associateBy { it.productOptionToken }
+    }
+
+    override fun createOrUpdateExistingIfRelevant(
+        session: WriteSession,
+        dbExistingEntity: DbShippingProductOptionFulfillmentPreferences?,
+        event: ProductOptionFulfillmentPreferencesEvent,
+    ): DbShippingProductOptionFulfillmentPreferences? {
+        if (dbExistingEntity == null) {
+            return super.createOrUpdateExistingIfRelevant(session, null, event)
+        }
+        if (event.version < dbExistingEntity.sourceVersion) {
+            return null
+        }
+        if (!dbExistingEntity.hasRelevantChanges(event)) {
+            return null
```

<a href="https://github.com/Faire/shared-eng/blob/main/faire-agentic-workflows/pr-ops/reviews/BADGES.md#priority-and-type"><picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/P1-State%20or%20timing-1b4b91?style=flat&amp;labelColor=da3633"><img alt="P1: State or timing" src="https://img.shields.io/badge/P1-State%20or%20timing-ddf4ff?style=flat&amp;labelColor=cf222e"></picture></a> <picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/general--review-6e7681?style=flat"><img alt="general-review" src="https://img.shields.io/badge/general--review-57606a?style=flat"></picture> <a href="https://github.com/Faire/shared-eng/blob/main/faire-agentic-workflows/pr-ops/reviews/BADGES.md#experiments"><picture><source media="(prefers-color-scheme: dark)" srcset="https://img.shields.io/badge/experiment-pi-1b4b91?style=flat&amp;labelColor=d1d9e0"><img alt="experiment: pi" src="https://img.shields.io/badge/experiment-pi-ddf4ff?style=flat&amp;labelColor=eaeef2"></picture></a>

> [!CAUTION]
> **Problem:** Skipping newer no-op events allows stale barcodes to overwrite the replica.

**Description:** The early return leaves `sourceVersion` unchanged even when a newer event has arrived. For example, after version 1 has barcode A, version 3 also has A and is skipped; a delayed version 2 with barcode B then passes the version check and replaces A, leaving the replica stale indefinitely. `BatchReplicatedEntityEventConsumer.kt:235` advances the watermark only when the update path runs.

**Suggested action:** Persist the newer `sourceVersion` even when the barcode contents are unchanged, and add a test delivering versions 1, 3, then 2.

<sub>[Feedback? #ai-code-review](https://faire.enterprise.slack.com/archives/C08RBQEQQ5U) · Reviewed by the pi engine (experiment). · Author can 👎🏼 to disable this finding and submit feedback.</sub>

[//]: # (faire-review-finding-id: 11ee21e5-cf54-4ad0-a352-f85dd184c6af)
[//]: # (faire-review-skill-id: cursor_review)
[//]: # (faire-review-engine-trace: run_id=01a29a2b-8b7b-4df0-8abb-972003cc66f3 lens=cursor_review model=openai/gpt-6.1-terra prompt_hash=sha256:3aab83884e86599f98fff4b56240cfd4a3391e4f8fb94ac4aaaf9a4f7cf6c77b)
[//]: # (faire-review-bot)

[//]: # (faire-review-sig:v1:c7506c10d2f063326051cc50060d557cb2764dbcd5890755c43f1aaa3ee09f29)


### ttzhou on `shipping/src/main/kotlin/com/faire/shipments/event_consumers/ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer.kt:104` (2026-12-21T21:46:55Z)

```diff
@@ -0,0 +1,108 @@
+package com.faire.shipments.event_consumers
+
+import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
+import com.faire.common.Token
+import com.faire.common.TokenType.PRODUCT_OPTION
+import com.faire.common.mapToSet
+import com.faire.core.event.BatchReplicatedEntityEventConsumer
+import com.faire.core.logging.TagProductArea
+import com.faire.core.logging.proto.ProductArea
+import com.faire.persistence.CrdbReadWrite
+import com.faire.persistence.ReadSession
+import com.faire.persistence.Transactor
+import com.faire.persistence.WriteSession
+import com.faire.persistence.createYawnCriteria
+import com.faire.settings.FulfillmentSetting.ENABLE_SHIPPING_PRODUCT_REPLICATION_261202
+import com.faire.settings.Settings
+import com.faire.shipping.fulfillment.persistence.cache.FbfBrandReplicationCache
+import com.faire.shipping.persistence.DbShippingProductOptionFulfillmentPreferences
+import com.faire.shipping.persistence.DbShippingProductOptionFulfillmentPreferencesTable
+import jakarta.inject.Inject
+import jakarta.inject.Singleton
+
+private const val FULFILLMENT_PREFERENCES_TXN_CHUNK_SIZE = 25
+
+/**
+ * Replicates FBF brands' `ProductOptionFulfillmentPreferencesEvent` stream into shipping's CRDB
+ * `product_option_fulfillment_preferences` table, keyed by `productOptionToken` and gated by a
+ * default-off kill switch, cached FBF brand membership, and field-level relevance checks.
+ */
+@Singleton
+@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
+internal class ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer @Inject constructor(
+    private val settings: Settings,
+    private val fbfBrandReplicationCache: FbfBrandReplicationCache,
+) : BatchReplicatedEntityEventConsumer<
+    DbShippingProductOptionFulfillmentPreferences,
+    ProductOptionFulfillmentPreferencesEvent,
+    Token<PRODUCT_OPTION>,
+    >() {
+    @Inject
+    @CrdbReadWrite
+    override lateinit var transactor: Transactor
+
+    override fun preFilter(
+        events: List<ProductOptionFulfillmentPreferencesEvent>,
+    ): List<ProductOptionFulfillmentPreferencesEvent> {
+        val brandTokens = events.mapToSet { it.brandToken }
+        if (brandTokens.isEmpty()) {
+            return listOf()
+        }
+
+        val enabledBrands = settings.batchRead(brandTokens, ENABLE_SHIPPING_PRODUCT_REPLICATION_261202)
+            .filterValues { it }
+            .keys
+        if (enabledBrands.isEmpty()) {
+            return listOf()
+        }
+
+        val fbfBrands = fbfBrandReplicationCache.filterFbfBrands(enabledBrands)
+        if (fbfBrands.isEmpty()) {
+            return listOf()
+        }
+
+        return events.filter { it.brandToken in fbfBrands }
+    }
+
+    override fun groupBatches(
+        events: Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentPreferencesEvent>,
+    ): Iterable<Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentPreferencesEvent>> {
+        return events.values
+            .sortedBy { it.productOptionToken.id }
+            .chunked(FULFILLMENT_PREFERENCES_TXN_CHUNK_SIZE) { chunk ->
+                chunk.associateBy { it.productOptionToken }
+            }
+    }
+
+    override fun toEntityKey(event: ProductOptionFulfillmentPreferencesEvent): Token<PRODUCT_OPTION> {
+        return event.productOptionToken
+    }
+
+    override fun getEntities(
+        session: ReadSession,
+        entityKeys: Collection<Token<PRODUCT_OPTION>>,
+    ): Map<Token<PRODUCT_OPTION>, DbShippingProductOptionFulfillmentPreferences> {
+        if (entityKeys.isEmpty()) return mapOf()
+
+        return session.createYawnCriteria(DbShippingProductOptionFulfillmentPreferencesTable) { prefs ->
+            addIn(prefs.productOptionToken, entityKeys)
+        }.list().associateBy { it.productOptionToken }
+    }
+
+    override fun createOrUpdateExistingIfRelevant(
+        session: WriteSession,
+        dbExistingEntity: DbShippingProductOptionFulfillmentPreferences?,
+        event: ProductOptionFulfillmentPreferencesEvent,
+    ): DbShippingProductOptionFulfillmentPreferences? {
+        if (dbExistingEntity == null) {
+            return super.createOrUpdateExistingIfRelevant(session, null, event)
+        }
+        if (event.version < dbExistingEntity.sourceVersion) {
+            return null
+        }
+        if (!dbExistingEntity.hasRelevantChanges(event)) {
+            return null
```

Interesting. Maybe have an agent look deeper at this and see if this problem also exists with existing replications 

### ttzhou on `shipping/src/main/kotlin/com/faire/shipping/persistence/DbShippingProductOptionFulfillmentPreferences.kt:97` (2026-12-22T15:42:52Z)

```diff
@@ -73,4 +76,34 @@ internal class DbShippingProductOptionFulfillmentPreferences internal constructo
     }
 
     override fun initialize(session: WriteSession, event: ProductOptionFulfillmentPreferencesEvent) = Unit
+
+    override fun syncChildEntities(session: WriteSession, event: ProductOptionFulfillmentPreferencesEvent) {
+        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
+            currentDbEntities = barcodes.toList(),
+            createsAndUpdates = event.fulfillmentBarcodes.distinct().withIndex().toList(),
+            getUniqueIdentifierFromInput = { it.value },
+            getUniqueIdentifierFromDbEntity = { it.fulfillmentBarcode },
+            createDbEntity = { (ordering, fulfillmentBarcode) ->
+                barcodes.add(
+                    DbShippingProductOptionFulfillmentBarcode.Factory.create(
+                        session = session,
+                        preferences = this,
+                        fulfillmentBarcode = fulfillmentBarcode,
+                        ordering = ordering,
+                    ),
+                )
+            },
+            updateDbEntity = { dbBarcode, (ordering, _) ->
+                if (dbBarcode.hasRelevantChanges(ordering)) {
```

similar thing here - have the agent check if there's an issue with sourceVersion/mismatched events. I'm beginning to wonder if the layouts usage of this is problematic
