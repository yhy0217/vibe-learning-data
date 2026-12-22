# Product Replication to Shipping Eng Design Doc

- **URL**: https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c?pvs=204
- **Path**: Teams / Engineering / Faire Scoping Docs / Product Replication to Shipping
- **Last Edited**: 2026-12-22T15:33:25.056Z

---

Here is the result of "fetch" for the Page with URL https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c as of 2026-12-22T18:16:04.173Z:
<page url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c">
<page-discussions discussion-count="48" url="pageDiscussions://41b2efb5-c25a-8048-8abd-e1cd324b012c">
<example-discussions>
<discussion id="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-805c-9ead-d6648469265a/4232efb5-c25a-8078-9670-001c4e18f5e0" comment-count="1" resolved="false" type="comment" context="block" text-context="eyed per p...e request.">
<comment id="4232efb5-c25a-800b-ac32-001da924f9e3" url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c?d=4232efb5c25a80789670001c4e18f5e0&amp;pvs=42#41b2efb5c25a805c9eadd6648469265a" user-url="user://2f64e056-e3ea-42cd-9190-71cf477c12f5/chinmaya.nathany@faire.com" datetime="2026-11-25T19:49:57.796Z">Is this true for updates too, eg: if 1 option updates, do we update the entire product?</comment>
</discussion>
<discussion id="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80e3-887b-ca11ec9b14f4/4222efb5-c25a-80b0-af2a-001c6b00b90d" comment-count="1" resolved="false" type="comment" context="inline" text-context="FBF">
<comment id="4222efb5-c25a-80a5-95a3-001dc976841f" url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c?d=4222efb5c25a80b0af2a001c6b00b90d&amp;pvs=42#41b2efb5c25a80e3887bca11ec9b14f4" user-url="user://2f64e056-e3ea-42cd-9190-71cf477c12f5/chinmaya.nathany@faire.com" datetime="2026-11-24T18:34:06.288Z">Are there any other codebase examples of selective replication? Is there a format we can follow? <br /><br />I agree that replicating the entire catalog feels very redundant </comment>
</discussion>
<discussion id="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/4222efb5-c25a-8012-ba72-f20e87c9ebf3/4222efb5-c25a-806b-ac78-001c4628ef3c" comment-count="2" resolved="false" type="comment" context="inline" text-context="Per-brand ...complete).">
<comment id="4222efb5-c25a-8009-b191-001d7894426d" url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c?d=4222efb5c25a806bac78001c4628ef3c&amp;pvs=42#4222efb5c25a8012ba72f20e87c9ebf3" user-url="user://2f64e056-e3ea-42cd-9190-71cf477c12f5/chinmaya.nathany@faire.com" datetime="2026-11-24T18:23:20.879Z">Thought: Is there a way to reuse the PublishableEntityBackfill logic filtered to a brand here?</comment>
<comment id="4222efb5-c25a-80e6-8be8-001d0bcb2631" url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c?d=4222efb5c25a806bac78001c4628ef3c&amp;pvs=42#4222efb5c25a8012ba72f20e87c9ebf3" user-url="user://2f64e056-e3ea-42cd-9190-71cf477c12f5/chinmaya.nathany@faire.com" datetime="2026-11-24T18:29:24.798Z">Also: How does the current initial product sync to ShipBob work? Can we use the same trigger?</comment>
</discussion>
</example-discussions>

</page-discussions>

<ancestor-path>
<parent-page url="https://app.notion.com/p/40e2efb5c25a80d5b179e7d36515ddd1" title="Product Replication to Shipping"/>
<ancestor-2-data-source url="collection://83bc87be-345f-42fd-9a1c-92a925eefb3b" name="Faire Scoping Docs"/>
<ancestor-3-database url="https://app.notion.com/p/4bd7bf8f167f4db49913fdefc6a8a3a1" title=""/>
<ancestor-4-page url="https://app.notion.com/p/4da91d6314cf4bb9b8b8b6da8a004fe8" title=""/>
<ancestor-5-page url="https://app.notion.com/p/8322043686a549808a349638d3767610" title=""/>
<ancestor-6-database url="https://app.notion.com/p/c4c7f27fe53645d6a257cc00ab56fdb6" title="Engineering"/>
<ancestor-7-page url="https://app.notion.com/p/b2c57e7c246c4331970a866a8ad8bad4" title="Teams"/>
</ancestor-path>
<properties>
{"title":"Product Replication to Shipping Eng Design Doc"}
</properties>
<iconMetadata>null</iconMetadata>
<content>
## <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80bd-9ae7-f75f54246458/41c2efb5-c25a-80e7-8eaa-001c8e4f9175">0. Open engineering decisions</span>

<table header-row="true">
<colgroup>
<col />
<col />
<col />
<col width="162.2265625" />
<col />
</colgroup>
<tr>
<td>
Decision
</td>
<td>
Options
</td>
<td>
Related section
</td>
<td>
Recommended Options
</td>
<td>
Final decision
</td>
</tr>
<tr>
<td>
Data scope
</td>
<td>
Option 1: FBF brands only (240 credentialed) vs. Option 2: all brands (\~260K)
</td>
<td>
2.2
</td>
<td>
Option 1: FBF brands only 
</td>
<td>
Option 1: FBF brands only (Aligned)
</td>
</tr>
<tr>
<td>
Replica shape
</td>
<td>
Option 1: pure copy of catalogs data and code mapper layer vs. Option 2: transformed <code>fulfillment_*</code> tables
</td>
<td>
3.1
</td>
<td>
Option 1: pure copy of catalogs data and code mapper layer
</td>
<td>
Option 1: pure copy and code mapper (Aligned)
</td>
</tr>
<tr>
<td>
Change detection
</td>
<td>
Option 1: desired-state hash vs. Option 2: <code>lastUpdated</code> / <code>lastSynced</code> timestamps
</td>
<td>
4.1.1
</td>
<td>
Option 1: desired-state hash 
</td>
<td>
Option 1: desired-state hash (Aligned)
</td>
</tr>
<tr>
<td>
Hop 2 trigger & filtering
</td>
<td>
Option 1: per-brand <code>DebouncerJobHandler</code> and brand-wide hash diff vs. Option 2: 15m polling and custom product-level <code>last_updated_at</code>
</td>
<td>
4.2
</td>
<td>
Option 1: per-brand <code>DebouncerJobHandler</code> and brand-wide hash diff (<i>requires 4.1.1 Option 1</i>)
</td>
<td>
Option 1: per-brand <code>DebouncerJobHandler</code> (Pending final sign-off)
</td>
</tr>
<tr>
<td>
Initial import (FBF-only)
</td>
<td>
Generic Named Filtered Event Backfill RPC (<code>StartNamedEntityBackfill</code>  • Backfila + <code>DirectEventPublisher</code>) vs. synchronous RPC pull via <code>InternalFetchEntityEventPayload</code>
</td>
<td>
3.3.1
</td>
<td>
Generic Named Filtered Event Backfill RPC (<code>StartNamedEntityBackfill</code>  • Backfila)
</td>
<td>
Generic Named Filtered Event Backfill RPC (Aligned with <code>#service-catalogs</code>; see [M1.1 Design Sketch](https://app.notion.com/p/4312efb5c25a80669745eee868634206))
</td>
</tr>
</table>

## 1. Overall architecture

```mermaid
flowchart LR
    catalogs["catalogs"] -->|"event snapshot + version"| replica["shipping local replica (6 CRDB tables)"]
    replica -->|"on material change (M2)"| debouncer["per-brand DebouncerJobHandler (15m)"]
    debouncer --> brandJob["SyncBrandProductsJob (one job per brand)"]
    replica -->|"read"| brandJob
    syncState["fulfillment_product_vendor_sync_states"] <-->|"read/write last_synced_hash"| brandJob
    brandJob -->|"push if desired_hash != last_synced_hash"| shipbob["ShipBob"]
    replica -->|"read (M3)"| otherJobs["inventory, bundle sync, brand lookup, inbound submit"]
    sweep["daily local hash sweep"] -->|"enqueue drifted brands"| brandJob
```

The flow has two hops:

<ul>
<li>
<b>Hop 1: catalogs to replica.</b> The consumers still listen to the three catalogs events, but write the event snapshot straight into the replica instead of calling <code>listProducts</code>. 
</li>
<li>
<b>Hop 2: replica to ShipBob, async and rate-paced.</b> One job per brand, triggered either by a 15-minute per-brand <code>DebouncerJobHandler</code> or a 15-minute polling task (<i>see 4.2</i>), reads the brand's local replica, builds the desired ShipBob state, and pushes products that changed (<i>see 4.1.1</i>) within ShipBob's rate budget.
</li>
</ul>

The two hops are decoupled, so ShipBob being slow or rate-limited never backs up the event consumers. Today the replica stores Faire catalog items only; if shipping later fulfills non-Faire products, the migration path is covered in 3.1.

## 2. Data to replicate

### 2.1 What data to use

<span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8068-a552-e090ecb6dc9d/41d2efb5-c25a-800a-b0be-001c28e5db75">Only the fields shipping uses today to build ShipBob requests (</span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8068-a552-e090ecb6dc9d/41d2efb5-c25a-800a-b0be-001c28e5db75"><code>ShipbobProductRequestFactory</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8068-a552-e090ecb6dc9d/41d2efb5-c25a-800a-b0be-001c28e5db75">, </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8068-a552-e090ecb6dc9d/41d2efb5-c25a-800a-b0be-001c28e5db75"><code>FulfillmentProductService</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8068-a552-e090ecb6dc9d/41d2efb5-c25a-800a-b0be-001c28e5db75">) and to run the three scheduled jobs.</span>

| Entity | Fields | Source today |
| --- | --- | --- |
| Product | <code>name</code>, <code>description</code>, <code>unitMultiplier</code>, <code>madeInCountry</code>, <code>lifecycleState</code>, <code>allowSalesWhenOutOfStock</code> (read by the inventory jobs) | product event / <code>listProducts</code> |
| Option | <code>name</code>, <code>brandCode</code> (SKU), <code>globalTradeItemNumber</code> (GTIN), <code>tariffCode</code> (fallback <code>predictedTariffCode</code>), <code>prices</code> (all valid geo wholesale prices: <code>wholesalePriceCents</code>  • <code>currency</code>, excluding <code>retailPriceCents</code>; USA selection stays in the code mapper), <code>productVariations</code> (<code>name</code>, <code>value</code>, <code>type</code>, <code>ordering</code>), <code>hasTesters</code>, <code>lifecycleState</code> <i>(</i><i><code>caseMeasurements</code></i><i> excluded from M1 replica; deferred to M3 decision)</i> | option event / <code>listProducts</code> |
| <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-806c-bb59-e07552516ff8/41d2efb5-c25a-800f-87d1-001ce8957129">Fulfillment preferences</span> | <code>fulfillmentBarcode</code>, <code>fulfillmentBarcodes</code> (the list; the single field is its first entry) | preferences event / <code>getProductOptionFulfillmentPreferences</code> |

### 2.2 Data scope: replicate FBF brands only vs. all brands

#### 2.2.1 Option 1: <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80e3-887b-ca11ec9b14f4/4222efb5-c25a-80b0-af2a-001c6b00b90d">FBF</span> brands only (Recommended)

FBF brands ⇒ Brands with linked fulfillment credentials (<code>unlinked_at IS NULL</code> and <code>fulfillment_vendor != FULFILLMENT_VENDOR_UNKNOWN</code>; \~237 active ShipBob brands today, excluding unlinked brands and vendor-agnostic for future fulfillment vendors).

- <b>Pros:</b>
  - Small footprint: storage, CRDB write load, and added CRDB cost are negligible (see 2.2.3).
  - Freshness of FBF data stays as it is today: events for other brands are still dropped in memory, so catalog-wide bursts don't add writes.
  - Small blast radius: load, lag, and backfills stay proportional to FBF usage, not to catalog size.
  - <u>Clear boundary: shipping holds product data only for brands with linked fulfillment credentials.</u>
- <b>Cons:</b>
  <ul>
  <li>
  More scope and code to build and maintain (raised in review): a trigger that imports a brand's catalog when it links ShipBob, a brand filter in the consumers, and unlink and retention logic. There are implementation about triggering and filtering but will need further adjustment to reuse.
  </li>
  <li>
  Per-brand onboarding import alongside live events (raised in review): mitigated by a generic Named Filtered Event Backfill RPC (<code>EventBackfill.StartNamedEntityBackfill</code> + Backfila + <code>DirectEventPublisher</code>, see 3.3.1 & [M1.1 Design Sketch](https://app.notion.com/p/4312efb5c25a80669745eee868634206)) that reads from replica and pushes canonical events into the same consumers, keeping <u>a single write mapping (</u><u><code>sync(event)</code></u><u>)</u> and clean service boundaries.
  </li>
  <li>
  Potential correctness risk: an event that arrives while a brand is being imported can be dropped if the brand filter doesn't see the new credential record in time (mitigated automatically by <code>FbfBrandReplicationCacheHibernateListener</code>, which invalidates the Redis cache post-commit on credential insert/delete/<code>unlinkedAt</code> change). No completion signal or cross-entity ordering guarantee is needed: each of the 3 named filters runs an independent Backfila backfill, and any rare mid-import partial push self-heals on the trailing 15m Hop 2 <code>DebouncerJobHandler</code> run via <code>desired_hash</code>.
  </li>
  <li>
  <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80fe-b198-c009ace1510c/4212efb5-c25a-8086-9a22-001c63bf7c6a">(Potential Cons) data is kept after a brand unlinks; how long to keep it stays an open question</span>. 
  </li>
  </ul>

<toggle>
<b>Existing work for reference: </b><code>shop-integration</code>  only copies brands that have had Shopify integration (selective copy)

- Design doc: [Shop-integration Product Event Replication Migration](https://app.notion.com/p/2fc2efb5c25a80d68f33e03c94e64aca) & [post-launch learnings playbook](https://app.notion.com/p/3572efb5c25a813787eec0df6aa31855) (shipped May 2026).
- Reusable / referable pieces:
  <ul>
  <li>
  Event filtering (<code>shouldConsume</code> + Redis cache): <code>ProductEventConsumer</code> / <code>FaireBrandProductOptionEventConsumer</code> override <code>shouldConsume</code> using <code>BrandActiveShopifyIntegrationCache</code> (10m Redis cache on primary DB, invalidated on link changes via Hibernate listener - see PR [#233644](https://github.com/faire/backend/pull/233644)).
  </li>
  <li>
  On-demand / missing-entity sync: <code>EnsureProductReplicationToShopIntegrationService</code> (extending <code>BaseEnsureProductReplicationService</code> via <code>InternalFetchEntityEventPayload</code>, also used by <code>carts</code>) feeds canonical events into the same consumers.
  </li>
  <li>
  learnings from their playbook like <code>@EndpointPriority(Priority.CRITICAL)</code> , cache invalidation on credential creation, and bounded batch sizes <mention url="https://app.notion.com/p/3572efb5c25a813787eec0df6aa31855">Learnings: Migrating Product Replication to shop-integration From Puller to Events</mention> 
  </li>
  </ul>
</toggle>

- <b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8083-bf1f-f0252ec04038/4212efb5-c25a-80e6-a2c3-001cffff25f8,discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8083-bf1f-f0252ec04038/4222efb5-c25a-8097-9a3c-001cc7b85a68">Required engineering work, if chosen:</span></b>
  - <b>Incremental eng work vs. Option 2 (all brands):</b>
    - <b>Consumer brand filter (</b><b><code>small</code></b><b>):</b> Batch <code>preFilter(events)</code> inlined in each consumer combining per-brand kill switch <code>FulfillmentSetting.ENABLE_SHIPPING_PRODUCT_REPLICATION_261202</code> (default-off) and <code>FbfBrandReplicationCache</code> (10m Redis-only loading cache with negative caching over <code>unlinked_at IS NULL AND fulfillment_vendor != FULFILLMENT_VENDOR_UNKNOWN</code>, auto-invalidated post-commit by <code>FbfBrandReplicationCacheHibernateListener</code>).
    - <b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/4222efb5-c25a-8012-ba72-f20e87c9ebf3/4222efb5-c25a-806b-ac78-001c4628ef3c">Per-brand onboarding trigger & </span></b><b>seed backfill (</b><b><code>small</code></b><b>, details in </b>[<b>3.3.1</b>](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c#41b2efb5c25a80c19dfee020ca585b12)<b>): </b>From <code>ShipbobOnboardingService.handleOauthCallback</code> (via retryable async job), call <code>catalogs</code>'s <code>EventBackfill.StartNamedEntityBackfill</code> RPC for the 3 brand filters with <code>BrandBackfillFilterParams</code> and <code>excludedConsumerNames</code> (no manual cache invalidation needed, no <code>listProducts</code> pagination, and no <code>initial_product_import_completed_at</code> column); reuse the same RPC from a rate-paced <code>shipping</code> Backfila for the \~240 existing FBF brands (batching up to 20 <code>brandTokens</code> per call<span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/4222efb5-c25a-8012-ba72-f20e87c9ebf3/4222efb5-c25a-806b-ac78-001c4628ef3c">).</span>
    - <b>Platform + </b><b><code>catalogs</code></b><b> named backfill flow (</b><b><code>small–medium</code></b><b>):</b> Add reusable <code>StartNamedEntityBackfill</code> RPC (<code>misk-core</code>, self-targeted via <code>MiskCaller</code>), <code>NamedEventBackfillFilter</code> registry & <code>TokenNamedPublishableEntityBackfill</code> (<code>core-events</code> + <code>backfila/client</code>), <code>idx_brand_token__product_option_token</code> on <code>product_option_fulfillment_preferences</code>, and 3 <code>catalogs</code> brand filters (<code>BRAND_NON_DELETED_PRODUCTS</code>, <code>BRAND_PRODUCT_OPTIONS</code>, <code>BRAND_FULFILLMENT_PREFERENCES</code>), keeping <code>catalogs</code> unaware of FBF/<code>shipping</code>.
    - <b>Unlink retention (</b><b><code>deferred</code></b><b>):</b> Keep rows while unlinked (3 brands today); retention TTL is <i><u>out of scope for v1 and handled as follow-on work.</u></i>
  - <b>Initial load:</b> Per-brand on ShipBob link (\~25 brands/month, median \~124 options — details in 2.2.3 / 2.2.4); single consumer write path (<code>sync(event)</code>) handles both live Kafka events and onboarding imports.

<toggle heading="h4">
2.2.2 Option 2: all brands (Alternative)

Every brand on Faire (\~260K, \~1,100x). FBF relevance is decided at read time.

- <b>Pros:</b>
  - No per-brand import trigger and brand filter needed (resolve cons of option 1)
  - One flow into the replica, use the same write path for events and initial load (no import is required). No catalogs changes required
  - Product data is already there if shipping later has a non-FBF use for it
- <b>Cons:</b>
  - Far more data and CRDB writes, nearly all of it for brands without ShipBob credentials (see 2.2.3). Higher CRDB cost; more compute and storage on the prod-shipping cluster, which has to clear the ROI bar (see 2.2.3).
  - A large one-time load that has to be coordinated with catalogs.
  - As opposite of pros of option 1: footprint, freshness of FBF data, blast radius, boundary
- <b>Required engineering work:</b>
  - <b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-809a-b4a3-d79dc51120a7/4212efb5-c25a-808b-ab5d-001c861a6d46">Initial load:</span></b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-809a-b4a3-d79dc51120a7/4212efb5-c25a-808b-ab5d-001c861a6d46"> one-time, \~380M rows (\~321M options + \~58M products), resumable and coordinated with catalogs' read load. The rate is ours to throttle and not measured: 500 rows/s \~8.8 days, 1,000 \~4.4 days, 2,000 \~2.2 days, 5,000 \~21 hours.</span>
  - <b>Write paths into the replica:</b> events + the one-time initial load. (If the load is a manual run of catalogs' existing <code>PublishableEntityBackfill</code> → with<code>targetServiceName</code> set to shipping, no brand filter,) the rows go through the same consumers write path in both scenarios
  - <b>Later schema changes or backfills:</b> every new column or backfill touches \~321M rows in CRDB.

Note: Widening from option 1 → option 2 the scope later is a backfill, not a redesign, since scope is a single predicate in the consumers.
</toggle>

#### <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8034-9706-e409ec459332/4212efb5-c25a-80b7-a299-001cf9cbbe24">2.2.3 Data volume, change and write load, and CRDB cost comparison</span>

<toggle heading="h4">
2.2.3.1 <b>Data volume</b> (non-deleted)

|  | Option 1: FBF brands only | Option 2: all brands |
| --- | --- | --- |
| Brands | 240 with a ShipBob credential record (237 active) | \~260K (\~1,100x) |
| Products | \~79K | \~57.9M (\~730x) |
| Options | \~174K | \~321M (\~1,850x) |
| Preferences rows | \~41K | \~57K (\~1.4x), across 1,005 brands |
| Storage | \~300K rows across the three tables<br />Options: \~42MB at \~240B/row for the replicated fields; a few hundred MB even at \~1KB per row; under 1GB with indexes and 3 replicas. | Options: \~77GB at \~240B/row; \~300-450GB with indexes and 3 replicas. On the prod-shipping cluster that is +\~300-450 GiB, \~42% used, under the 60% target ([Scaling CockroachDB](https://app.notion.com/p/Scaling-CockroachDB-2b76ebb4a40545e292a7633f935c0c15?pvs=21)). |
| Share of stored options that belong to brands with ShipBob credentials | 100% | \~0.05% |
</toggle>

<toggle heading="h4">
2.2.3.2 <b>Change and write load</b>

|  | Option 1: FBF brands only | Option 2: all brands |
| --- | --- | --- |
| Product + option events per day (Datadog) | \~20K written (est.) | \~15M typical, \~23M peak day (\~750x). <code>shipping-worker</code> already consumes every one of them today (\~8.5M option events/day) and drops non-FBF brands in memory; this option turns them into CRDB writes, and shipping uses \~0.15% of them. |
| Option events per minute (Datadog) | not measured separately | median \~8K, p99 \~17-26K, max \~61K (\~1K/s) |
| Options whose ShipBob fields changed per day | 0.5K-1.4K | \~4.8M (\~3,400-9,600x) |
| New options per day | 27-56 | \~875K |
| Average CRDB writes | \~20K event writes/day (est., \~0.2/s), under 1% of current load | 66/s today to \~130-240/s. Lower bound: daily distinct changed rows (\~66/s). Upper bound: one write per Kafka event (\~175/s, up to \~15M writes a day), no fan-out. |
| Peak CRDB writes | negligible | \~1,100/s (125/s today; 1K/s+ from event bursts) |
| <code>shipping-worker</code> event delay (<code>delay_since_publish</code>) | Stays as today (filter-only processing): p50 \~2s and p99 \~7-13s; hourly p99 already reaches \~7 min during bursts (max \~39 min). | Not measurable. <br />Given every event becomes a CRDB write, the delay is expected to grow during catalog-wide bursts. |
</toggle>

<toggle heading="h4">
2.2.3.3 <b>CRDB cost</b>

<table header-row="true" header-column="true">
<tr>
<td></td>
<td>
Option 1: FBF brands only
</td>
<td>
Option 2: all brands
</td>
</tr>
<tr>
<td>
Storage cost
</td>
<td>
negligible
</td>
<td>
\~\$0 short term; \~\$100-150/month if valued as provisioned storage (300-450 GiB × \$0.00046/GiB-hour × 730 hours) ([Infrastructure & Cost Reference](https://app.notion.com/p/Infrastructure-Cost-Reference-33e2efb5c25a8146a2f1fc55da187968?pvs=21))
</td>
</tr>
<tr>
<td>
Compute cost
</td>
<td>
no change
</td>
<td>
Expected: 8 to 16 vCPU per node, \~+\$2.7K/month (\~+\$33K/year). Pessimistic: 32 vCPU per node, \~+\$7.8K/month (\~+\$93K/year). Today the cluster costs \~\$3.6K/month (\$2.9K compute + \$0.7K storage) ([Infrastructure & Cost Reference](https://app.notion.com/p/Infrastructure-Cost-Reference-33e2efb5c25a8146a2f1fc55da187968?pvs=21))
</td>
</tr>
<tr>
<td>
ROI bar
</td>
<td>
n/a
</td>
<td>
\$33-93K/year needs \~\$1-2.8M/year of extra GMV (\$1/year of infra needs \$30 of GMV, post haircut); the pessimistic case is above the \$80K/year Finance review line; hard-to-measure benefits raise the bar ([ROI Guidance](https://app.notion.com/p/Evaluating-Infrastructure-Tradeoffs-ROI-Guidance-3102efb5c25a80a1836debb96eaa0e47?pvs=21))
</td>
</tr>
</table>
</toggle>

#### 2.2.4 Queries, sources and caveats

<toggle>
Queries, sources, and caveats for the numbers above are in the toggle below.

Snowflake → daily <code>ANALYTICS.CANONICAL_SNAPSHOTS</code> tables

- FBF Brands in scope:

```sql
SELECT fulfillment_vendor,
       COUNT(DISTINCT brand_token) AS credentialed_brands,
       COUNT(DISTINCT IFF(unlinked_at IS NULL
             AND (refresh_token_expires_at IS NULL OR refresh_token_expires_at >= CURRENT_TIMESTAMP()),
             brand_token, NULL)) AS active_brands
FROM ANALYTICS.SHIPPING.FULFILLMENT_CREDENTIALS
GROUP BY 1;
```

| FULFILLMENT\_VENDOR | CREDENTIALED\_BRANDS | ACTIVE\_BRANDS |
| --- | --- | --- |
| SHIPBOB | 240 | 237 |

- Data volume for all FBF brands:

```sql
WITH brands AS (
  SELECT DISTINCT brand_token,
         (unlinked_at IS NULL
          AND (refresh_token_expires_at IS NULL OR refresh_token_expires_at >= CURRENT_TIMESTAMP())) AS is_active
  FROM ANALYTICS.SHIPPING.FULFILLMENT_CREDENTIALS
  WHERE fulfillment_vendor = 'SHIPBOB'
),
po AS (SELECT br.token AS brand_token, po.product_id
       FROM ANALYTICS.CANONICAL_SNAPSHOTS.PRODUCT_OPTIONS po
       JOIN ANALYTICS.CANONICAL_SNAPSHOTS.BRANDS br ON br.id = po.brand_id AND br.ds = po.ds
       WHERE po.ds = '2026-11-14' AND po.state <> 'DELETED'
         AND br.token IN (SELECT brand_token FROM brands)),
o  AS (SELECT brand_token, COUNT(DISTINCT product_id) AS products, COUNT(*) AS options FROM po GROUP BY 1),
pr AS (SELECT brand_token, COUNT(*) n FROM ANALYTICS.CATALOGS.PRODUCT_OPTION_FULFILLMENT_PREFERENCES GROUP BY 1)
SELECT b.is_active,
       COUNT(*)                      AS brands,
       SUM(COALESCE(o.products,0))   AS products,
       SUM(COALESCE(o.options,0))    AS options,
       SUM(COALESCE(pr.n,0))         AS preferences,
       MEDIAN(COALESCE(o.options,0)) AS median_options_per_brand,
       MAX(COALESCE(o.options,0))    AS max_options_per_brand,
       MAX(COALESCE(o.products,0))   AS max_products_per_brand
FROM brands b
LEFT JOIN o  USING (brand_token)
LEFT JOIN pr USING (brand_token)
GROUP BY 1;
```

| IS\_ACTIVE | BRANDS | PRODUCTS | OPTIONS | PREFERENCES | MEDIAN\_OPTIONS\_PER\_BRAND | MAX\_OPTIONS\_PER\_BRAND | MAX\_PRODUCTS\_PER\_BRAND |
| --- | --- | --- | --- | --- | --- | --- | --- |
| true | 237 | 78,926 | 173,824 | 40,771 | 124 | 30,880 | 5,171 |
| false | 3 | 16 | 17 | 0 | 8 | 9 | 9 |

- All brands, and the daily change rate:

```sql
-- All brands, non-deleted options
SELECT COUNT(DISTINCT brand_id) AS brands, COUNT(DISTINCT product_id) AS products, COUNT(*) AS options
FROM ANALYTICS.CANONICAL_SNAPSHOTS.PRODUCT_OPTIONS
WHERE ds = '2026-11-14' AND state <> 'DELETED';

-- Daily change rate: options new or changed between consecutive snapshots
-- h_shipbob is an approximation of the pushed fields: it includes retail prices and dimensions,
-- which aren't pushed, and misses GTIN, barcodes, testers, country of origin and description
-- (all brands on a 5% sample, MOD(id, 20) = 0, scaled x20; credentialed brands in full)
WITH snap AS (
  SELECT ds, id,
         HASH(name, brand_code, predicted_tariff_code, actual_tariff_code, wholesale_prices, retail_prices,
              state, length_cm, width_cm, height_cm, weight_kg) AS h_shipbob,
         HASH(name, brand_code, predicted_tariff_code, actual_tariff_code, wholesale_prices, retail_prices,
              sample_prices, state, length_cm, width_cm, height_cm, weight_kg, num_available, is_in_stock,
              backordered_until, is_preorderable, has_samples, is_sold_in_pre_packs) AS h_any
  FROM ANALYTICS.CANONICAL_SNAPSHOTS.PRODUCT_OPTIONS
  WHERE ds IN ('2026-11-11', '2026-11-12') AND MOD(id, 20) = 0
)
SELECT COUNT_IF(o.id IS NULL) AS new_options,
       COUNT_IF(n.h_shipbob <> o.h_shipbob) AS shipbob_fields_changed,
       COUNT_IF(n.h_any <> o.h_any) AS any_field_changed
FROM snap n LEFT JOIN snap o ON o.id = n.id AND o.ds = '2026-11-11'
WHERE n.ds = '2026-11-12';
```

| Scope | BRANDS | PRODUCTS | OPTIONS | NEW\_OPTIONS / DAY | SHIPBOB\_FIELDS\_CHANGED / DAY | ANY\_FIELD\_CHANGED / DAY |
| --- | --- | --- | --- | --- | --- | --- |
| Credentialed FBF brands (full) | 240 | \~79K | \~174K | 27-56 | 511-1,410 (0.5K-1.4K) | 5,349-10,057 |
| All brands (5% sample x20) | \~260K | \~57.9M | \~321M | \~875K | \~4.8M | — |

- CRDB today: the prod-shipping cluster is 3 nodes x 8 vCPU x 700 GiB in us-east-1, per <code>platform-configs/infra/terraform/sox/value/shipping/env.production.yaml</code>; 412 of \~2,066 GiB used, CPU 7% avg / 14% busiest node, 66 writes/s avg / 125 peak (Datadog <code>crdb_dedicated.*{cluster:prod-shipping}</code>, last 7 days).
- Prices: nodes with 8 / 16 / 32 vCPU cost \$1.32 / \$2.57 / \$4.87 per hour; storage is \$0.00046 per GiB-hour ([Infrastructure & Cost Reference](https://app.notion.com/p/33e2efb5c25a8146a2f1fc55da187968)).
- Event volume: <code>faire.event.published_event_count</code> for the <code>products</code> and <code>product-options</code> streams, last 30 days (<code>product-options</code> 6.4M-16.1M/day, <code>products</code> 3.7M-8.3M/day). Preferences events are negligible (under 2.5K/day). The FBF-scope figure applies the credentialed brands' share of changed options (\~0.15%: credentialed brands' daily changed options divided by all brands' daily changed options from the snapshot query) to the total.
- Changed and new options: consecutive daily snapshots (2026-11-11 to 11-14), all brands on a 5% sample. An option edited several times in a day counts once, so these are lower bounds.
- ROI bar: [Evaluating Infrastructure Tradeoffs: ROI Guidance](https://app.notion.com/p/3102efb5c25a80a1836debb96eaa0e47).
- Initial load durations are arithmetic; a staging load test sets the real rate.

Caveats: events are not writes (duplicates, replays, and changes to fields we don't replicate can be skipped; copying product fields onto option rows would multiply writes, depending on the schema). Rows/s is not statements/s, since batched upserts write many rows per statement. The CPU needed for the extra writes is a judgment call, not a load test.
</toggle>

## <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80c0-bdfb-e47d7c2b606c/4212efb5-c25a-80f7-bfb9-001c7ca54dd2">3. Hop 1: catalogs to replica</span>

### <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8027-a376-fe03682b1c86/41c2efb5-c25a-8025-9e6d-001c7c614afc">3.1 Replica shape: pure copy of catalogs data vs. shipping-owned transformed </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8027-a376-fe03682b1c86/41c2efb5-c25a-8025-9e6d-001c7c614afc"><code>fulfillment_*</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8027-a376-fe03682b1c86/41c2efb5-c25a-8025-9e6d-001c7c614afc"> tables</span>

Both options add three parent CRDB tables (one per event stream: <code>DbShippingProduct</code>, <code>DbShippingProductOption</code>, <code>DbShippingProductOptionFulfillmentPreferences</code>) plus three normalized child tables (<code>DbShippingProductOptionPrice</code>, <code>DbShippingProductOptionVariation</code>, <code>DbShippingProductOptionFulfillmentBarcode</code>) storing only the fields in 2.1. Each parent entity extends <code>DbReplicatedEntity</code> and is written by <code>BatchReplicatedEntityEventConsumer</code> on the CRDB transactor (updating its child tables in the same transaction via <code>syncChildEntities</code>). Because these tables are CRDB-only with no monolith MySQL twins, they are registered in <code>ShippingProductReplicationEntitiesModule</code> and <code>ShippingCatalogsEntitiesModule</code> rather than <code>ShippingReplicatedTable</code>. Keeping one parent table per event stream preserves one writer and one <code>sourceVersion</code> per row. Only \~1/4 of FBF options have a preferences row (40,771 of 173,824; missing means no barcode), and <code>fulfilledByFaireOutOfStockBehavior</code> on the preferences event is omitted because shipping no longer reads it ([#317469](https://github.com/faire/backend/pull/317469)).

<b>What blocks non-Faire products in either option:</b> <code>fulfillment_product_vendor_matches</code> and inbound shipment items key items by Faire <code>productOptionToken</code> (fulfillment request items reference a vendor match row plus item type, and order push sends <code>productOptionToken</code> to ShipBob as the reference ID). Supporting non-Faire products requires migrating vendor matches and inbound shipment items to a shipping-owned item identity regardless of replica table names.

#### 3.1.1 Option 1: Pure copy of catalogs data (Recommended)

Six normalized CRDB tables mirroring catalogs' structure (3 parent tables: <code>products</code>, <code>product_options</code>, <code>product_option_fulfillment_preferences</code>; and 3 child tables: <code>product_option_prices</code>, <code>product_option_variations</code>, <code>product_option_fulfillment_barcodes</code> — backed by <code>DbShippingProduct*</code> entities with <code>@Entity(name = "shipping_*")</code>), keyed by Faire tokens with catalogs' field semantics.

<span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8083-a873-fc56c135c73b/41d2efb5-c25a-8021-a7c0-001c6fd2e024">The push builds </span><b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8083-a873-fc56c135c73b/41d2efb5-c25a-8021-a7c0-001c6fd2e024"><u>an explicit, vendor-agnostic fulfillment domain layer</u></span></b><b><u> (</u></b><b><u><code>FulfillmentProduct</code></u></b><b><u> / </u></b><b><u><code>FulfillmentItem</code></u></b><b><u>)</u></b> in code and passes it to a ShipBob mapper.

<toggle>
Proposed table structures & fields to replicate

- <code>products</code> (from <code>ProductEvent</code>)
  | Column | Event source & notes |
  | --- | --- |
  | <code>token</code> | <code>event.token</code> (Faire product token, primary key) |
  | <code>brand_token</code> | <code>event.brandToken</code> (indexed) |
  | <code>name</code>, <code>description</code> | <code>event.name</code>, <code>event.description</code> (<code>description</code> is only used for customs description) |
  | <code>unit_multiplier</code> | <code>event.unitMultiplier</code> |
  | <code>made_in_country</code> | <code>event.madeInCountry</code> |
  | <code>lifecycle_state</code> | <code>event.lifecycleState</code> |
  | <code>allow_sales_when_out_of_stock</code> | <code>event.allowSalesWhenOutOfStock</code> (read by inventory sync) |
  | <code>version</code>, <code>source_version</code> | local Hibernate <code>@Version</code>; <code>event.version</code> |
- <code>product_options</code> (from <code>ProductOptionEvent</code>)
  | Column | Event source & notes |
  | --- | --- |
  | <code>token</code> | <code>event.token</code> (Faire option token, primary key) |
  | <code>product_token</code>, <code>brand_token</code> | <code>event.productToken</code>, <code>event.brandToken</code> (indexed) |
  | <code>name</code> | <code>event.name</code> |
  | <code>brand_code</code> | <code>event.brandCode</code> (catalogs' raw brand SKU field) |
  | <code>gtin</code> | <code>event.globalTradeItemNumber</code> |
  | <code>tariff_code</code>, <code>predicted_tariff_code</code> | <code>event.tariffCode</code>, <code>event.predictedTariffCode</code> (stored raw; fallback resolved in code mapper at push time) |
  | <code>wholesale_price_cents</code> | USA wholesale price from <code>event.prices</code> (or raw <code>prices</code>) |
  | <code>has_testers</code>, <code>case_measurements</code>, <code>lifecycle_state</code> | <code>event.hasTesters</code>, <code>event.caseMeasurements</code>, <code>event.lifecycleState</code> |
  | <code>product_variations</code> | <code>event.productVariations</code> (ordered variation list; used at push time to derive <code>option.displayName</code> as <code>""</code> for default options or <code>variations.joinToString(" / ") { it.value }</code>, matching <code>listProducts</code> parity; <code>variationFieldsByLocale</code> is <code>@Deprecated</code> and omitted) |
  | <code>version</code>, <code>source_version</code> | local Hibernate <code>@Version</code>; <code>event.version</code> |
- <code>product_option_fulfillment_preferences</code> (from <code>ProductOptionFulfillmentPreferencesEvent</code>)
  | Column | Event source & notes |
  | --- | --- |
  | <code>product_option_token</code> | <code>event.productOptionToken</code> (primary key) |
  | <code>brand_token</code>, <code>product_token</code> | <code>event.brandToken</code>, <code>event.productToken</code> (indexed) |
  | <code>fulfillment_barcodes</code> | <code>event.fulfillmentBarcodes</code> (list; single <code>fulfillmentBarcode</code> is its first entry) |
  | <code>version</code>, <code>source_version</code> | local Hibernate <code>@Version</code>; <code>event.version</code> |
</toggle>

<toggle>
<code>FulfillmentItem</code> code transformation in high level

Existing foundation: <code>FulfillmentCreateProductRequest</code> / <code>FulfillmentUpdateProductRequest</code> + <code>ShipbobProductRequestFactory</code>.

```kotlin
data class FulfillmentProduct(
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val name: String,
    val description: String?,
    val unitsPerItem: Long,
    val countryOfOrigin: Country?,
    val items: List<FulfillmentItem>, // active variants to sync
)

data class FulfillmentItem(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val name: String,
    val vendorSku: String,          // optionToken.id
    val brandSku: String?,          // raw brandCode
    val gtin: String?,
    val fulfillmentBarcodes: List<String>,
    val tariffCode: String?,        // tariffCode ?: predictedTariffCode
    val declaredValueCents: Long?,  // customs value (USA wholesale price * unitMultiplier for case packs; per-each for testers)
    val hasTesters: Boolean,
)
```

1. <b>Replica tables → </b><b><code>FulfillmentProduct</code></b><b> / </b><b><code>FulfillmentItem</code></b><b> (vendor-agnostic):</b>
   - Join <code>products</code> + non-deleted <code>product_options</code> + <code>product_option_prices</code> (selecting <code>country == Country.USA</code>) + <code>product_option_variations</code> (ordered by <code>ordering ASC</code>) + <code>LEFT JOIN product_option_fulfillment_preferences</code> / <code>product_option_fulfillment_barcodes</code> (ordered by <code>ordering ASC</code>) for the <code>product_token</code> (filtering out unbarcoded options if the brand's barcode-only sync flag is on).
   - Resolve derived Faire rules: <code>tariffCode = tariffCode ?: predictedTariffCode</code>, <code>declaredValueCents</code> from <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8016-b248-fd73cad1c217/4212efb5-c25a-80dd-beaa-001c071f053f">USA wholesale price \* </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8016-b248-fd73cad1c217/4212efb5-c25a-80dd-beaa-001c071f053f"><code>unitMultiplier</code></span> (per-each for testers), <code>vendorSku = option.token.id</code>, barcode list per multi-barcode flag, and <code>hasTesters</code> flag.
2. <b><code>FulfillmentProduct</code></b><b> → ShipBob request (</b><b><code>ShipbobProductRequestFactory</code></b><b>):</b>
   - Apply ShipBob-only formatting: name formatting, cached 125-char LLM customs description, packaging/return IDs, separate <code>tester-</code> product requests, and ShipBob product/variant IDs from <code>fulfillment_product_vendor_matches</code>.
</toggle>

- <b>Pros:</b>
  - Simplest write and correctness model: one source per row, one <code>sourceVersion</code>, strictly Faire-sourced rows.
  - No mixed write source; won’t require a write-enforcer exemption (see Option 2, cons <i>Mixed write semantics for non-Faire rows</i>).
  - Proven internal precedent: matches <code>shop-integration</code> (<code>DbFaireBrandProduct</code> / <code>faire_brand_products</code> - a brand-scoped copy keyed by Faire token paired with a separate match table).
  - Easy to change transformation rules: derived fields are resolved in code, so rule changes don't require rewriting or re-importing replica rows.
  - Avoids designing a fulfillment schema before concrete non-Faire product requirements exist.
- <b>Cons:</b>
  - The fulfillment domain model lives only in code rather than the database schema.
  - Non-Faire products cannot live in these tables; supporting them later requires migrating to <code>fulfillment_*</code> tables (upgrade path in toggle below).
- <b>Required engineering work:</b>
  - <b>Consumers (bound in </b><b><code>ShippingProductReplicationModule</code></b><b>):</b> <code>ShippingProductBatchReplicatedEntityEventConsumer</code> and <code>ShippingProductOptionBatchReplicatedEntityEventConsumer</code> extend <code>CrdbBatchReplicatedExposedEntityEventConsumer</code>; <code>ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer</code> extends <code>BatchReplicatedEntityEventConsumer</code> keyed by <code>productOptionToken</code> (injecting <code>@CrdbReadWrite transactor</code>). All three use <code>batchSize = 100</code> and <code>MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION</code>; the option and preferences consumers chunk transactions to 25 sorted tokens via <code>groupBatches</code>. Consumers run at default <code>NON_CRITICAL</code> priority during M1 dark mirroring and will be evaluated for <code>@EndpointPriority(Priority.CRITICAL)</code> before M2 production reads.
  - <b>Code-level fulfillment mapper:</b> Build <code>FulfillmentItem</code> from the six replica tables (selecting <code>country == Country.USA</code> from <code>product_option_prices</code> and ordering <code>product_option_variations</code> / <code>product_option_fulfillment_barcodes</code> by <code>ordering ASC</code>) at push time, then map to ShipBob requests.

<toggle>
Upgrade path from Option 1 to Option 2, if non-Faire products are needed later

1. Add the <code>fulfillment_*</code> tables (own shipping <code>token</code>, <code>source</code>, nullable Faire tokens).
2. Backfill them once locally from the existing replica tables (zero catalogs calls), then point the consumers at them with the transform in <code>sync(event)</code>.
3. Point the <code>FulfillmentItem</code> builder at the new tables (the ShipBob mapper stays unchanged), then drop the old copy tables.
4. Migrate <code>fulfillment_product_vendor_matches</code> and inbound shipment items to the shipping-owned tokens (fulfillment request items follow vendor matches; order push also needs updating because it sends <code>productOptionToken</code> to ShipBob as the reference ID).
5. Add a direct shipping write path for non-Faire products, resolving the <code>ReplicatedEntityWriteEnforcer</code> question in Option 2's cons.
</toggle>

<toggle heading="h4">
3.1.2 <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8077-81b2-cbc29803976d/41d2efb5-c25a-808f-b523-001c2d63553c">Option 2</span>: shipping-owned transformed <code>fulfillment_*</code> tables, transformed at write time (Alternative)

Events write straight into transformed tables (<code>fulfillment_products</code>, <code>fulfillment_product_options</code>, <code>fulfillment_option_preferences</code>), converting fields to fulfillment semantics in <code>sync(event)</code>, with a shipping-generated <code>token</code>, <code>source</code> (<code>FAIRE</code>), and nullable Faire tokens so non-Faire rows could share the tables.

<toggle>
Proposed table structures & transform rules

- <code>fulfillment_products</code> (from <code>ProductEvent</code>)
  | Column | Filled from (<code>sync(event)</code>) | Notes |
  | --- | --- | --- |
  | <code>token</code> | shipping-owned; generated by shipping | Row identity, a new shipping token type (<i><b>NOT</b></i> inherited from catalogs). |
  | <code>source</code> | set by the writer | <code>FAIRE</code> / <code>NON_FAIRE</code>. |
  | <code>product_token</code> | <code>event.token</code> | Nullable and unique; consumer looks up Faire rows by it. Null for non-Faire rows. |
  | <code>brand_token</code> | <code>event.brandToken</code> | Indexed. |
  | <code>name</code>, <code>description</code> | <code>event.name</code>, <code>event.description</code> | <code>description</code> is only used to build customs description. |
  | <code>units_per_item</code> | <code>event.unitMultiplier</code> | Renamed to fulfillment semantics. |
  | <code>country_of_origin</code> | <code>event.madeInCountry</code> | Renamed to fulfillment semantics. |
  | <code>lifecycle_state</code> | <code>event.lifecycleState</code> | Copied as-is. |
  | <code>allow_sales_when_out_of_stock</code> | <code>event.allowSalesWhenOutOfStock</code> | Faire-only meaning, read by inventory sync. Null for non-Faire rows. |
  | <code>version</code>, <code>source_version</code> | local Hibernate <code>@Version</code>; <code>event.version</code> | <code>source_version</code> unused by non-Faire rows. |
- <code>fulfillment_product_options</code> (from <code>ProductOptionEvent</code>)
  | Column | Filled from (<code>sync(event)</code>) | Notes |
  | --- | --- | --- |
  | <code>token</code> | shipping-owned; generated by shipping | Row identity, a new shipping token type (<i><b>NOT</b></i> inherited from catalogs). |
  | <code>source</code> | set by the writer | <code>FAIRE</code> / <code>NON_FAIRE</code>. |
  | <code>product_option_token</code> | <code>event.token</code> | Nullable and unique; consumer looks up Faire rows by it. Null for non-Faire rows. |
  | <code>product_token</code> | <code>event.productToken</code> | Links Faire rows to their product (an option event can arrive before its product event, so the link cannot be the product row's shipping token). How non-Faire rows link is open. |
  | <code>brand_token</code> | <code>event.brandToken</code> | Indexed with <code>product_token</code>. |
  | <code>name</code> | <code>event.name</code> | Copied as-is (see option-name open question). |
  | <code>brand_sku</code> | <code>event.brandCode</code> | Renamed to fulfillment semantics. |
  | <code>vendor_sku</code> | <code>event.token</code> (Faire option token) | Materialized at write time as the SKU sent to the vendor. Existing values must not change; <code>tester-</code> SKU prefix stays derived at push time. |
  | <code>gtin</code> | <code>event.globalTradeItemNumber</code> | Renamed. |
  | <code>tariff_code</code> | <code>event.tariffCode ?: event.predictedTariffCode</code> | Fallback resolved at write time. |
  | <code>declared_value_cents</code> | USA wholesale price in <code>event.prices</code> | Extracted at write time. |
  | <code>has_testers</code> | <code>event.hasTesters</code> | Stays a flag (1 row per event; tester rows are not split out). |
  | <code>case_measurements</code> | <code>event.caseMeasurements</code> | Read by case measurements sync. |
  | <code>lifecycle_state</code> | <code>event.lifecycleState</code> | Soft-deleted options are deactivated on ShipBob. |
  | <code>version</code>, <code>source_version</code> | local Hibernate <code>@Version</code>; <code>event.version</code> | <code>source_version</code> unused by non-Faire rows. |
- <code>fulfillment_option_preferences</code> (from <code>ProductOptionFulfillmentPreferencesEvent</code>)
  | Column | Filled from (<code>sync(event)</code>) | Notes |
  | --- | --- | --- |
  | <code>product_option_token</code> | <code>event.productOptionToken</code> | Primary key (kept in its own table so each row has one event stream and one <code>source_version</code>). |
  | <code>brand_token</code>, <code>product_token</code> | <code>event.brandToken</code>, <code>event.productToken</code> | Populated on <code>ProductOptionFulfillmentPreferencesEvent</code> by catalogs; indexed for scans by brand and product. |
  | <code>barcodes</code> | <code>event.fulfillmentBarcodes</code> | List (<code>fulfillmentBarcode</code> is its first entry). Non-Faire rows would need barcodes keyed by the shipping option token; open. |
  | <code>version</code>, <code>source_version</code> | local Hibernate <code>@Version</code>; <code>event.version</code> | <code>source_version</code> unused by non-Faire rows. |
</toggle>

- <b>Pros:</b>
  - Single table layer with no raw catalogs copy underneath and no derived table to keep in sync.
  - Matches shipping's order-side precedent (shipping-owned fulfillment request tables rather than copied upstream tables), making the fulfillment model visible in the schema.
  - Rows without Faire tokens can live in the same tables later.
- <b>Cons:</b>
  <ul>
  <li>
  <b>Mixed write semantics for non-Faire rows:</b> Faire rows rely on <code>sourceVersion</code> and the replication framework, whereas non-Faire rows would be written directly by shipping. 

  <toggle>
  <code>ReplicatedEntityWriteEnforcer</code> runs on every Hibernate insert/update for <code>DbReplicatedEntity</code> tables

  - For <code>source = FAIRE</code>, rows are updated from catalogs events using the replication framework's <code>sourceVersion</code> checks and consumer write path.
  - For <code>source = NON_FAIRE</code>, rows would be inserted and updated directly by shipping APIs/services.
  - Supporting both in the same table requires either a permanent <code>@ReplicatedEntityWriteEnforcerException</code> (not ideal; intended only as a temporary migration exemption and disables write protection for the whole table)
    - e.g. <code>DbFaireBrandProduct</code>'s "temporary" exemption <code>FD-328020</code> in <code>shop-integration</code> is still in place today

    <p>
    or making <code>fulfillment_*</code> regular shipping-owned entities and hand-rolling <code>sourceVersion</code> comparison, batch collapsing, and idempotent upserts in the consumers.
    </p>
  </toggle>
  </li>
  <li>
  <b>Re-import cost on rule changes:</b> changing a transformation rule requires re-importing existing rows.
  </li>
  <li>
  <b>Premature abstraction:</b> Designed before concrete non-Faire requirements exist; how non-Faire options link to products and how non-Faire barcodes are keyed remain open.
  </li>
  </ul>
- <b>Required engineering work:</b>
  - <b>Consumers:</b> Because <code>row.token != event.token</code> (shipping token vs. Faire <code>p_...</code> / <code>po_...</code>), none of the three tables can use the 5-line <code>CrdbBatchReplicatedExposedEntityEventConsumer</code> directly → each subclasses <code>BatchReplicatedEntityEventConsumer</code> (\~25 lines to look up rows by Faire token, like <code>ShippingBrandMilestoneBatchReplicatedEntityEventConsumer</code>), and still registers normally in <code>ShippingReplicatedTable</code>.
  - <b>Write-time transforms + ShipBob mapper:</b> Materialize fulfillment field names and derived values (<code>tariff_code</code> fallback, <code>declared_value_cents</code>, <code>vendor_sku</code>) in <code>sync(event)</code>, while keeping ShipBob-only logic (packaging, return preferences, name format, derived <code>tester-</code> SKU prefix) in the push-time ShipBob mapper.
  - <b>Later non-Faire support:</b> Still requires migrating <code>fulfillment_product_vendor_matches</code> and inbound shipment items off Faire tokens, plus solving mixed writes and non-Faire foreign keys.
</toggle>

### 3.2 Replica write rules (versions, material changes, barcodes, names)

- <b>Out-of-order safety comes from the framework:</b> <code>BatchReplicatedEntityEventConsumer</code> only writes when <code>event.version >= row.sourceVersion</code>, dropping stale or duplicate snapshots automatically.
- <b>Barcodes stored ungated; settings applied at push time:</b> Catalogs' barcode edits bump the parent preferences <code>version</code> and emit the full <code>fulfillmentBarcodes</code> list on <code>ProductOptionFulfillmentPreferencesEvent</code> ([#316735](https://github.com/faire/backend/pull/316735), [#317891](https://github.com/faire/backend/pull/317891)). The replica always stores the full list; flags like <code>ENABLE_MULTIPLE_FULFILLMENT_BARCODES_PER_PO_261102</code> ([#320965](https://github.com/faire/backend/pull/320965)) emit no events and are read only when building ShipBob requests.
- <b>Product & option names (verified against </b><b><code>listProducts</code></b><b>):</b> <code>InternalGeneralProductLoaderService.listProducts</code> runs without a locale context, so <code>product.name</code> returns <code>getUntranslatedName()</code> (identical to <code>ProductEvent.name</code>) — we do <b>not</b> replicate <code>ProductEvent.machineTranslatedEnglishName</code>. For options, shipping sends <code>option.displayName ?: option.name</code>, where <code>DbCatalogProductOption.toWire</code> computes <code>displayName</code> as <code>""</code> for default options or <code>variations.joinToString(" / ") { it.value }</code>. Because <code>ProductOptionEvent</code> omits <code>displayName</code>, we replicate <code>ProductOptionEvent.productVariations</code> (ordered) and derive <code>displayName</code> at push time for 100% parity with <code>listProducts</code>; <code>variationFieldsByLocale</code> is <code>@Deprecated</code> and omitted.
- <b>Batch pre-filtering (</b><b><code>preFilter</code></b><b>) & child-level material-change check (</b><b><code>hasRelevantChanges</code></b><b>):</b> Rather than single-event <code>shouldConsume</code>, all three consumers inline batch <code>preFilter(events)</code>: (1) batch-read the default-off per-brand kill switch <code>FulfillmentSetting.ENABLE_SHIPPING_PRODUCT_REPLICATION_261202</code>, then (2) call <code>FbfBrandReplicationCache.filterFbfBrands(enabledBrands)</code> (10m Redis-only cache with negative caching, auto-invalidated post-commit by <code>FbfBrandReplicationCacheHibernateListener</code>) to drop non-FBF/disabled traffic before opening a CRDB transaction. For accepted events, parent entities (<code>DbShippingProduct</code>, <code>DbShippingProductOption</code>, <code>DbShippingProductOptionFulfillmentPreferences</code>) follow <code>BatchReplicatedEntityEventConsumer</code>'s default behavior — unconditionally advancing <code>sourceVersion</code> when <code>event.version >= row.sourceVersion</code> (no parent-level <code>createOrUpdateExistingIfRelevant</code> skip) — while the three child entities (<code>DbShippingProductOptionPrice</code>, <code>DbShippingProductOptionVariation</code>, <code>DbShippingProductOptionFulfillmentBarcode</code>) retain <code>hasRelevantChanges</code> inside <code>syncChildEntities</code> via <code>DbEntityCollectionPersistor.updateByUniqueIdentifiers</code> to skip unchanged child-row updates.
  ```mermaid
  flowchart TD
      kafka["Kafka / DirectEventPublisher receives catalog events (batchSize = 100)"] --> gate1{"Gate 1: preFilter(events)<br/>1) ENABLE_SHIPPING_PRODUCT_REPLICATION_261202 on?<br/>2) FbfBrandReplicationCache.filterFbfBrands (linked FBF brand)?"}
      gate1 -->|"No (~99% of catalog)"| drop1["Drop immediately (no DB read or write)"]
      gate1 -->|"Yes"| ver{"event.version >= row.sourceVersion?"}
      ver -->|"No (stale)"| drop2["Drop stale event"]
      ver -->|"Yes"| write["Upsert parent row (advance sourceVersion) &amp; reconcile child rows via hasRelevantChanges (25-token chunks for Option/Prefs)"]
  ```

### 3.3 Initial import: event-payload import

Unedited products never emit Kafka events, so existing catalog rows must be loaded into the replica when a brand onboards (or during initial seeding).

<b>Recommended unified approach:</b> Across both Data Scope options (see 2.2), initial import ingests rows as canonical <code>ProductEvent</code>, <code>ProductOptionEvent</code>, and <code>ProductOptionFulfillmentPreferencesEvent</code> payloads into the exact same <code>BatchReplicatedEntityEventConsumer</code> (<code>sync(event)</code>) write path as live Kafka events. This keeps a single field mapping, uses native <code>sourceVersion</code> monotonic checks against concurrent live edits (including preferences), and goes through standard <code>allowReplicatedEntityWrites</code> enforcement. Only the event delivery mechanism differs between 2.2.1 (per-brand) and 2.2.2 (full catalog).

<h4>
3.3.1 Under Data Scope Option 1 (FBF brands only): generic event-triggered async republish via <code>DirectEventPublisher</code> 
</h4>

When scope = FBF brands only, <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80cf-8d88-d2d995c963f5/41d2efb5-c25a-806d-b179-001cdf4e00a3">shipping runs a per-brand import in two cases: (1) when a brand links ShipBob, and (2) once across the \~240 existing credentialed brands in Milestone 1</span> (also reusable for drift repair or post-outage recovery).

- <b>Platform & catalogs building blocks (see </b>[<b>M1.1 Design Sketch</b>](https://app.notion.com/p/4312efb5c25a80669745eee868634206)<b>):</b>
  - <code>EventBackfill.StartNamedEntityBackfill</code> RPC (<code>misk-core</code> <code>StartNamedEntityBackfillAction</code>, <code>@AnyServiceAccess</code>) — validates <code>filterName</code> and <code>filterParamsJson</code>, derives target service strictly from Linkerd <code>MiskCaller.service</code> (stripping <code>-web</code> / <code>-worker</code>), and starts a <code>TokenNamedPublishableEntityBackfill</code> run on Backfila.
  - <code>NamedEventBackfillFilter</code> registry (<code>core-events</code>) + <code>TokenNamedPublishableEntityBackfill</code> (<code>YawnKeyedBackfill(useReplica = true)</code>) — reads from source replica and delivers via <code>PublishableEntityEventSubmitter</code> → <code>DirectEventPublisher</code> over gRPC <code>PostEvents</code> (forwarding <code>excludedConsumerNames</code>; zero global Kafka broadcast).

```txt
Shipping service                                     Catalogs service
      │
      ├── 1. Brand links ShipBob (handleOauthCallback)
      │      ├─ Write fulfillment_credentials
      │      └─ FbfBrandReplicationCacheHibernateListener auto-invalidates Redis cache post-commit
      │
      ├── 2. Call StartNamedEntityBackfill RPC ──────────▶ 3. StartNamedEntityBackfillAction (misk-core)
      │      for each of the 3 named filters:                 ├─ Derive target = caller.service (shipping)
      │        • BRAND_NON_DELETED_PRODUCTS                   ├─ Decode & validate BrandBackfillFilterParams
      │        • BRAND_PRODUCT_OPTIONS                        └─ Start TokenNamedPublishableEntityBackfill on Backfila
      │        • BRAND_FULFILLMENT_PREFERENCES                           │
      │      with filterParamsJson = {brandTokens: [...]}                ▼
      │      and excludedConsumerNames = [legacy push]        4. Backfila (useReplica = true)
      │      (Existing ~240 brands: throttled shipping           ├─ Query replica via named Yawn filter
      │       Backfila batching up to 20 brandTokens/call)       │  (Preferences loadBatch skips orphan rows)
      │                                                          └─ DirectEventPublisher -> PostEvents to shipping-worker
      │                                                             (skips excludedConsumerNames; no global Kafka)
      │                                                                  │
      └── 5. Standard replicated consumers ◀─────────────────────────────┘
             (same sync(event) + sourceVersion guard as live Kafka;
              no completion signal or cross-entity ordering — Hop 2 Debouncer + desired_hash converges)
```

1. <b>Onboarding & automatic cache invalidation (</b><b><code>shipping</code></b><b>):</b> When <code>ShipbobOnboardingService.handleOauthCallback</code> writes <code>DbFulfillmentCredentials</code>, <code>FbfBrandReplicationCacheHibernateListener</code> automatically invalidates the Redis cache post-commit (<code>PostCommitTaskClassification.CACHE_INVALIDATION</code>) so live Kafka consumers admit events for the brand immediately (no manual invalidation call needed).
2. <b>Trigger 3 named backfills via RPC (</b><b><code>shipping</code></b><b>, M1.4):</b> From an async retryable job, call <code>catalogs</code>'s <code>EventBackfill.StartNamedEntityBackfill</code> RPC (via <code>EventBackfillClientFactory</code>) for <code>BRAND_NON_DELETED_PRODUCTS</code>, <code>BRAND_PRODUCT_OPTIONS</code>, and <code>BRAND_FULFILLMENT_PREFERENCES</code>, passing Wire-JSON <code>BrandBackfillFilterParams</code> (1–20 <code>brandTokens</code>) and <code>excludedConsumerNames</code> (skipping legacy ShipBob push consumers). Ensure <code>ENABLE_SHIPPING_PRODUCT_REPLICATION_261202</code> is enabled for the brand beforehand. For the one-time seed of \~240 existing FBF brands, a throttled <code>shipping</code> Backfila invokes the same RPC (batching up to 20 brands/call to minimize full-PK scans under v1's unfiltered <code>UnshardedPartitionProvider</code>).
3. <b>Replica read & direct delivery (</b><b><code>catalogs</code></b><b> + Backfila):</b> <code>TokenNamedPublishableEntityBackfill</code> executes each filter's indexed Yawn criteria on the <code>catalogs</code> read replica (<code>product_option_fulfillment_preferences</code> uses the new <code>idx_brand_token__product_option_token</code> index and <code>LEFT_OUTER_JOIN productOption</code> to skip orphans), then publishes batches directly to <code>shipping-worker</code> via <code>DirectEventPublisher</code> while skipping <code>excludedConsumerNames</code>. <code>catalogs</code> stays completely unaware of FBF or <code>shipping</code>.
4. <b>Same consumer path, no completion signal or cross-entity ordering (</b><b><code>shipping</code></b><b>):</b> Direct-published events enter the exact same <code>BatchReplicatedEntityEventConsumer</code> (<code>sync(event)</code>) write path as live Kafka events; overlaps with live edits are handled natively by <code>sourceVersion</code> checks. Because the 3 filters run as independent Backfila jobs with no cross-entity ordering guarantee or <code>initial_product_import_completed_at</code> column, any rare mid-import partial state self-heals on the trailing 15m Hop 2 <code>DebouncerJobHandler</code> run via <code>desired_hash</code>.

- <b>Pros (compared to synchronous </b><b><code>InternalFetchEntityEventPayload</code></b><b> pull, direct </b><b><code>listProducts</code></b><b> mapping, or manual Backfila):</b>
  - <b>Vs. synchronous </b><b><code>InternalFetchEntityEventPayloadAction</code></b><b> pull (rejected in </b><b><code>#service-catalogs</code></b><b>):</b> Reads from <code>catalogs</code> replica instead of primary DB, leverages Backfila batching/retries/lag-throttling/UI pause, avoids adding a non-token enum to global <code>token.proto</code>, removes <code>listProducts</code> pagination from <code>shipping</code>, and builds a reusable cross-service backfill primitive.
  - <b>Vs. mapping </b><b><code>listProducts</code></b><b> + </b><b><code>getProductOptionFulfillmentPreferences</code></b><b> directly:</b> Keeps a single <code>sync(event)</code> mapping, standard consumer write enforcement, and versioned preferences.
  - <b>Vs. manual </b><b><code>PublishableEntityBackfill</code></b><b> alone:</b> Supports programmatic self-service triggering on future FBF signups while reusing Backfila's operational controls.
- <b>Cons & mitigations:</b>
  - v1 uses standard unfiltered <code>UnshardedPartitionProvider(useReplica = true)</code> + <code>backfillCriteria</code> (sufficient for correctness; an opt-in filtered <code>PartitionProvider</code> / <code>BoundingRangeStrategy</code> is tracked as a non-blocking follow-up optimization). Batching up to 20 <code>brandTokens</code> per seed call reduces scan count.
  - No explicit completion signal or cross-entity ordering across the 3 Backfila runs: mitigated by Hop 2's 15m <code>DebouncerJobHandler</code> trailing run and <code>desired_hash</code> convergence.
- <b>Required engineering work:</b>
  - <b>In platform (</b><b><code>backfila/client</code></b><b>, </b><b><code>core-events</code></b><b>, </b><b><code>misk-core</code></b><b>, </b><b><code>protos</code></b><b> — M1.1 PRs </b>[<b>#339344</b>](https://github.com/Faire/backend/pull/339344)<b>–</b>[<b>#339372</b>](https://github.com/Faire/backend/pull/339372)<b>):</b> Config-aware <code>primaryKeyHibernateName(config)</code>, <code>NamedEventBackfillFilter</code> + <code>NamedEventBackfillFilterModule</code> + <code>NamedEventBackfillFilterParamsDecoder</code>, <code>PublishableEntityEventSubmitter.excludedConsumerNames</code>, <code>TokenNamedPublishableEntityBackfill</code>, and <code>EventBackfill.StartNamedEntityBackfill</code> RPC + <code>StartNamedEntityBackfillAction</code>.
    - In <code>ShipbobOnboardingService.handleOauthCallback</code>, invalidate the FBF brand filter cache and emit the generic per-brand republish request event (no <code>listProducts</code> pagination and no <code>initial_product_import_completed_at</code> column).
    - Add a throttled Backfila in <code>shipping</code> to emit the same trigger event across the \~240 existing FBF brands (reusable for post-outage recovery).
  - <b>In </b><b><code>catalogs</code></b><b> (M1.1 PRs </b>[<b>#339377</b>](https://github.com/Faire/backend/pull/339377)<b>, </b>[<b>#339384</b>](https://github.com/Faire/backend/pull/339384)<b>):</b> Add <code>idx_brand_token__product_option_token</code> on <code>product_option_fulfillment_preferences</code>, define <code>BrandBackfillFilterParams</code> in <code>protos/src/main/proto/faire/catalogs/products/brand_backfill_filter_params.proto</code>, and register the 3 brand filters in <code>BrandEventBackfillFiltersModule</code>.
    - Define the generic per-brand republish request event in <code>catalogs-client-events</code> (taking <code>brandToken</code> and <code>targetServiceName</code>).
    - Add a consumer (modeled on <code>CatalogsDeleteBrandTranslationOverridesEventConsumer</code>) that reads brand product tokens from replica and fans out bounded chunk jobs.
    - Add the chunk job handler that batch-loads <code>Product</code>, <code>ProductOption</code>, and <code>ProductOptionFulfillmentPreferences</code> (with barcode prefetch) from replica and publishes via <code>DirectEventPublisher.publishBatch</code>.
  - <b>In </b><b><code>shipping</code></b><b> (M1.4):</b> From <code>ShipbobOnboardingService.handleOauthCallback</code> (via retryable async job), invoke <code>StartNamedEntityBackfill</code> for the 3 filters with <code>excludedConsumerNames</code> (cache invalidation is already automatic via <code>FbfBrandReplicationCacheHibernateListener</code>); add a throttled Backfila in <code>shipping</code> invoking the same RPC across existing FBF brands (batching up to 20 <code>brandTokens</code>/call).

<toggle heading="h4">
3.3.2 Under Data Scope Option 2 (all brands): one-time targeted re-send via <code>PublishableEntityBackfill</code> 

When scope = all brands, initial import only runs once when seeding the empty tables → a manual Backfila run is sufficient.

Catalogs runs its existing Backfila job <code>PublishableEntityBackfill</code> once per entity (<code>DbCatalogProduct</code>, <code>DbCatalogProductOption</code>, <code>DbCatalogProductOptionFulfillmentPreferences</code>) with <code>targetServiceName</code> set to shipping (sending via <code>DirectEventPublisher</code> RPC only to shipping, never <code>ALL_SERVICES_UNSAFE</code>) and no <code>sqlFilter</code>. Events enter the same shipping consumers with <code>sourceVersion</code> checks, so concurrent live edits are never overwritten.

- <b>Required engineering work:</b>
  - <b>No new import code in </b><b><code>shipping</code></b><b> or </b><b><code>catalogs</code></b><b>:</b> Reuses <code>PublishableEntityBackfill</code> and the replica consumers as-is; once complete, newly linked ShipBob brands already have their catalog in CRDB with no onboarding import step.
  - <b>Operational coordination:</b> Throttle and monitor catalogs read-replica load and shipping CRDB write load across \~380M total events (\~21 hours at 5,000 rows/s to \~8.8 days at 500 rows/s; calibrated in staging) and confirm Backfila completion before Milestone 1 validation.
</toggle>

## <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80be-8448-ddf0d36f8d52/4212efb5-c25a-80bc-aec1-001c034777d4">4. Hop 2: replica to ShipBob</span>

### 4.1 Sync state

<span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4212efb5-c25a-804b-bc51-001c168ab5f3,discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4232efb5-c25a-8089-bac3-001c0b34623e">A separate CRDB table — </span><s><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4212efb5-c25a-804b-bc51-001c168ab5f3,discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4232efb5-c25a-8011-8198-001cff4beecd,discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4232efb5-c25a-8089-bac3-001c0b34623e"><code>fulfillment_product_sync_states</code></span></s><s><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4212efb5-c25a-804b-bc51-001c168ab5f3,discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4232efb5-c25a-8089-bac3-001c0b34623e"> </span></s><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4212efb5-c25a-804b-bc51-001c168ab5f3,discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4232efb5-c25a-8089-bac3-001c0b34623e"><code>fulfillment_product_vendor_sync_states</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4212efb5-c25a-804b-bc51-001c168ab5f3,discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4232efb5-c25a-8089-bac3-001c0b34623e"> (</span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4212efb5-c25a-804b-bc51-001c168ab5f3,discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4232efb5-c25a-8089-bac3-001c0b34623e"><code>DbFulfillmentProductVendorSyncState</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4212efb5-c25a-804b-bc51-001c168ab5f3,discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4232efb5-c25a-8089-bac3-001c0b34623e">, regular </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4212efb5-c25a-804b-bc51-001c168ab5f3,discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4232efb5-c25a-8089-bac3-001c0b34623e"><code>DbTimestampedEntity</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4212efb5-c25a-804b-bc51-001c168ab5f3,discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4232efb5-c25a-8089-bac3-001c0b34623e">, not a replicated entity) tracking per-product ShipBob push progress: whether a product has pending changes, when it last synced, and whether repeated errors parked it. Proposed column schemas for both options are in 4.1.1.1 and 4.1.1.2 below.</span>

- <i><b>Why a separate table rather than columns on </b></i><i><b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80cd-86ce-c15880499552/4212efb5-c25a-8000-8830-001cd2dc33ac"><code>fulfillment_product_vendor_matches</code></span></b></i><i><b>:</b></i> vendor matches has a product-level row (null option token) and <code>lastSyncedAt</code>, so sync state could merge into it later, but today:
  - <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8098-9702-ffa3ddae9611/4212efb5-c25a-8048-ae8d-001c8e6c44ee">Vendor-match rows require a non-null </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8098-9702-ffa3ddae9611/4212efb5-c25a-8048-ae8d-001c8e6c44ee"><code>vendorProductId</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8098-9702-ffa3ddae9611/4212efb5-c25a-8048-ae8d-001c8e6c44ee"> and only exist </span><i><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8098-9702-ffa3ddae9611/4212efb5-c25a-8048-ae8d-001c8e6c44ee">after</span></i><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8098-9702-ffa3ddae9611/4212efb5-c25a-8048-ae8d-001c8e6c44ee"> the first successful ShipBob create, whereas sync state is needed </span><i><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8098-9702-ffa3ddae9611/4212efb5-c25a-8048-ae8d-001c8e6c44ee">before</span></i><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8098-9702-ffa3ddae9611/4212efb5-c25a-8048-ae8d-001c8e6c44ee"> the first push (to track pending and first-push failures).</span>
    - Consideration about relaxing <code>vendorProductId</code> to nullable - more invasive and risky: <code>FulfillmentProductVendorMatchesQueries</code> and existing callers (<code>existsByProductToken</code>, <code>findVendorProductIdByTokenAndVendor</code>, inventory/shipment/fulfillment-request paths, etc.) assume that a row's existence implies the product is already created in ShipBob with a non-null <code>vendorProductId</code>, so every query and caller would need <code>vendorProductId IS NOT NULL</code> guards.
  - <code>fulfillment_product_vendor_matches</code> is still MySQL-routed per product during its CRDB migration, so it cannot join the CRDB replica-write transaction (<code>Txn 1</code>).
  - ShipBob Prepacks is also adding rows to <code>fulfillment_product_vendor_matches</code> with <code>product_option_token = NULL</code> and a non-null <code>prepack_recipe</code>, so keeping sync state in a dedicated <code>fulfillment_product_vendor_sync_states</code> table is simpler and safer than overloading and retrofitting the existing table.

#### 4.1.1 Change Detection Mechanisms: Hash vs. Timestamps

Mechanisms to decide what changed and whether a pending product actually needs a ShipBob API call. (Note: Hop 2 only tracks and hashes the \~79K products belonging to FBF brands, regardless of whether Hop 1 replicates FBF brands only or all brands.)

#### 4.1.1.1 Option 1: hash of the desired state (Recommended)

Each round hashes the canonical desired ShipBob state of a pending product (options and barcodes sorted, tester products included, no ShipBob IDs, versioned by <code>hash_version</code>) and pushes only when it differs from <code>last_synced_hash</code>.

<toggle>
<span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8020-8600-f4ca91e7083d/4232efb5-c25a-80ad-9bf4-001cbed8b82e">Proposed</span> table structures, if chosen

<i>Dropped vs. previous draft: </i><i><code>hash_version</code></i><i> (embedded in hash input), </i><i><code>attempt_count</code></i><i> & </i><i><code>last_completed_attempt</code></i><i> (per-brand </i><i><code>GlobalLock</code></i><i>), </i><i><code>last_failure_reason</code></i><i> (logged instead), and </i><i><code>synced_up_to_at</code></i><i> & </i><i><code>last_synced_at</code></i><i> (merged into </i><i><code>last_sync_started_at</code></i><i>).</i>

| <b>Column</b> | <b>Written by</b> | <b>Notes</b> |
| --- | --- | --- |
| <code>token</code>, <code>(fulfillment_vendor, product_token)</code> | Push job (<code>Opt 1</code>) / Consumer or Push job (<code>Opt 2</code>) | Unique key per <code>(vendor, product)</code>, matching <code>DbFulfillmentProductVendorMatches</code>. Keyed per product because ShipBob pushes all variants in one request. |
| <code>brand_token</code> | Push job (<code>Opt 1</code>) / Consumer (<code>Opt 2</code>) | Indexed; used for per-brand scans, daily sweep, and clearing state on reconnect. |
| <code>last_synced_hash</code> | Push job | <code>ContentDigest.SHA_256</code> of canonical desired ShipBob state with schema version embedded in the hashed input (<code>"$SCHEMA_VERSION:" + payload</code>, matching <code>SafetyKitPayloadFingerprinter</code>). <code>null</code> forces a push. |
| <code>last_sync_started_at</code> | Push job | Consolidates <code>synced_up_to_at</code> & <code>last_synced_at</code>. Observability-only in 4.2 Option 1; watermark (<code>last_updated_at > last_sync_started_at</code>, updated conditionally) in 4.2 Option 2. |
| <code>last_attempt_at</code> | Push job | Timestamp of most recent push attempt; drives <code>last_attempt_at ASC NULLS FIRST</code> ordering so <code>5xx</code> items do not head-of-line block. |
| <code>failure_count</code> | Push job (<code>Opt 1</code>) / Push job & Consumer (<code>Opt 2</code>) | Incremented only on <code>4xx</code> business errors (not <code>5xx</code>/timeouts). Parked at <code>>= threshold</code> (1 retry/day); cleared on success (and on replica edit in 4.2 Option 2). |
| <code>last_failed_hash</code> | Push job | <b>4.2 Option 1 only.</b> <code>desired_hash</code> that hit the last <code>4xx</code>. Since Hop 1 does not touch this table, Hop 2 checks <code>isParked = failure_count >= threshold && last_failed_hash == desired_hash</code> so fixing a parked product un-parks and retries immediately. |
| <code>last_updated_at</code> | Consumer (<code>Txn 1</code>) via <code>markDirty</code> | <b>4.2 Option 2 only.</b> Explicit domain column (<code>protected set</code>, <b>never</b> Hibernate <code>DbTimestampedEntity.updated_at</code>). Bumped on stored replica column changes; pending when <code>last_updated_at > last_sync_started_at</code>. |
| <code>created_at</code>, <code>updated_at</code>, <code>version</code> | Hibernate (<code>DbTimestampedEntity</code> & <code>@Version</code>) | Standard Hibernate audit/optimistic-lock columns (never used for sync watermarking). |

<toggle>
<i>Previous draft table </i>

| <b>Column</b> | <b>Written by</b> | <b>Notes</b> |
| --- | --- | --- |
| <code>token</code> (or composite PK) + <code>(fulfillment_vendor, product_token)</code> | Consumer (first write) / Push job | Unique key per <code>(vendor, product)</code>, matching <code>DbFulfillmentProductVendorMatches</code>. <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-805c-9ead-d6648469265a/4232efb5-c25a-80ff-a4db-001c27372771">K</span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-805c-9ead-d6648469265a/4232efb5-c25a-80ff-a4db-001c27372771,discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-805c-9ead-d6648469265a/4232efb5-c25a-8078-9670-001c4e18f5e0">eyed per product (not per option) because ShipBob pushes all variants in one request.</span> |
| <code>brand_token</code> | Consumer (first write) | Indexed; 15-minute task and daily sweep scan by brand, and reconnecting clears state by brand. |
| <s><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-806b-8d77-c906e5c13161/4232efb5-c25a-80b1-9e79-001c22b68e33"><code>synced_up_to_at</code></span></s><s> </s><s><i>(called </i></s><s><i><code>lastSynced</code></i></s><s><i> in Option 2)  </i></s><code>last_sync_started_at</code> | Push job (Txn 2, conditional) | Set to the <code>last_updated_at</code> value read at push start (<code>WHERE synced_up_to_at < :readValue</code>) so edits arriving mid-push stay pending. <code>null</code> = never synced. |
| <code>last_synced_hash</code> | Push job (Txn 2) | Hash of the canonical desired ShipBob state from the last successful push. <code>null</code> forces a push (initial onboarding, reconnect, or stale-run recovery). |
| <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/7a12efb5-c25a-830a-b25b-817bb0993ecf/4232efb5-c25a-80b8-86e2-001c19eab157"><code>last_updated_at</code></span> <i>(or monotonic counter)</i> | Consumer (Txn 1) / explicit setting bump | Forward-only "change marker" (<code>GREATEST(now(), last_updated_at + 1us)</code>), bumped whenever any stored replica column changes (<span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/7a12efb5-c25a-830a-b25b-817bb0993ecf/4232efb5-c25a-806c-9b31-001c5bc48539">excluding </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/7a12efb5-c25a-830a-b25b-817bb0993ecf/4232efb5-c25a-806c-9b31-001c5bc48539"><code>version</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/7a12efb5-c25a-830a-b25b-817bb0993ecf/4232efb5-c25a-806c-9b31-001c5bc48539"> / </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/7a12efb5-c25a-830a-b25b-817bb0993ecf/4232efb5-c25a-806c-9b31-001c5bc48539"><code>source_version</code></span>; stored columns are already scoped to shipping's needs, and the hash decides whether to push). Product is pending when <code>last_updated_at > synced_up_to_at</code>. |
| <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80d1-a18c-c8e6a464ad3c/4232efb5-c25a-80c1-bd15-001cb618ee56"><code>failure_count</code></span> | Push job / Consumer | Incremented only on <code>4xx</code> business errors (not <code>5xx</code>/timeouts); cleared on success or when a new replica edit arrives. Rows with <code>failure_count >= threshold</code> are <b>parked</b>. |
| <code>last_attempt_at</code> | Push job | Timestamp of the most recent push attempt. Pending products are picked <b>least-recently-attempted first</b> (<code>NULLS FIRST</code>) so <code>5xx</code>-failing items don't block the queue. |
| <code>created_at</code>, <code>updated_at</code>, <code>version</code> | Hibernate (<code>DbTimestampedEntity</code> + <code>@Version</code>) |  |
| <s><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8041-82e3-e44838a0435d/4252efb5-c25a-8016-a02b-001cfd6262ca"><code>hash_version</code></span></s> | <s>Push job (Txn 2)</s> | <s>Version of the desired-state hashing algorithm.</s> |
| <s><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8031-9e39-eba30e382e34/4232efb5-c25a-80c5-a8fd-001cf22b0bcb"><code>last_synced_at</code></span></s> | <s>Push job (Txn 2)</s> | <s>Wall-clock timestamp of the last successful push to ShipBob (observability).</s> |
| <s><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80d4-86a4-f6ab9d002cd1/4232efb5-c25a-8084-8d9c-001c9eabec94"><code>last_failure_reason</code></span></s> | <s>Push job</s> | <s>Error summary from the last failed push (includes option-level details such as </s><s><code>VariantHasInventory</code></s><s> or </s><s><code>DuplicateVariantNames</code></s><s>); cleared on success.</s> |
| <s><code>attempt_count</code></s> | <s>Push job (at start)</s> | <s>Monotonically incremented when a push starts (paired with </s><s><code>last_completed_attempt</code></s><s> to catch concurrent in-flight reordering when a stalled process outlives the brand lease).</s> |
| <s><code>last_completed_attempt</code></s> | <s>Push job (Txn 2)</s> | <s>Set to </s><s><code>attempt_count</code></s><s> when a push finishes cleanly; mismatch detects overlapping attempts and forces a re-push next round.</s> |
</toggle>
</toggle>

- <b>Pros:</b>
  - <b>Local-only daily sweep:</b> Recomputes hashes across all \~79K FBF products in CRDB and marks only mismatches pending → zero ShipBob, catalogs, or LLM calls (whereas timestamps have no record of what was last pushed and can only sweep by blindly re-pushing all \~79K products).
  - <b>Automatically catches non-event drift:</b> Feature-flag flips (e.g. enabling multi-barcode sync), request-builder code fixes, or missed markers don't emit Kafka events or advance <code>lastUpdated</code> → the local daily sweep automatically finds and pushes only the exact affected products without manual timestamp backfills.
  - <b>Skips no-op pending items:</b> Clears pending without calling ShipBob when desired state is unchanged.
- <b>Cons:</b>
  - <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-802a-a227-eed5bd6c931e/4212efb5-c25a-80ef-95e6-001c5a0acb58">Extra code </span><s><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-802a-a227-eed5bd6c931e/4212efb5-c25a-80ef-95e6-001c5a0acb58">and one small cache table</span></s><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-802a-a227-eed5bd6c931e/4212efb5-c25a-80ef-95e6-001c5a0acb58">: canonical desired-state hashing, </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-802a-a227-eed5bd6c931e/4212efb5-c25a-80ef-95e6-001c5a0acb58"><code>hash_version</code></span><s><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-802a-a227-eed5bd6c931e/4212efb5-c25a-80ef-95e6-001c5a0acb58">, and caching nondeterministic LLM customs summaries so hashes stay stable</span></s><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-802a-a227-eed5bd6c931e/4212efb5-c25a-80ef-95e6-001c5a0acb58">.</span>
- <b>Required engineering work:</b>
  - <b>Canonical desired state + </b><b><code>hash_version</code></b><b>:</b> Deterministic state builder shared with request generation.
  - <s><b>Customs description cache (</b></s><s><b><code>ShipbobCustomsDescriptionAiSummarizer</code></b></s><s><b>):</b></s><s> Descriptions over 125 chars call an LLM behind </s><s><code>ENABLE_SHIPBOB_AI_CUSTOMS_DESCRIPTION_SUMMARIZATION_260402</code></s><s>. Cache summaries in CRDB keyed by </s><s><code>(raw_description_hash, summarizer_version)</code></s><s>; generate only in the push job (a cache miss counts as changed in sweep); </s><s><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8074-9102-c5325957df3b/41c2efb5-c25a-80cf-be3b-001c1127abaf">never cache failures</span></s><s>.</s> <i>(Excluded from scope for now — AI customs summarizer is not enabled yet.)</i>
  - <b>Daily local sweep:</b> Scheduled CRDB scan recomputing hashes for active FBF brands and marking mismatches pending.
  - <s>Handle Portkey summarization failures so a Portkey outage never blocks ShipBob creation or inbound shipments</s>
    - <s>Alert on Portkey summarization failures (today </s><s><code>ShipbobCustomsDescriptionAiSummarizer</code></s><s> only logs at </s><s><code>info</code></s><s>)</s>
    - <s>On Portkey failure during </s><s><b>product create</b></s><s> (no </s><s><code>vendorProductId</code></s><s> yet), fall back to deterministic 125-char truncation, while leaving </s><s><code>last_synced_hash = null</code></s><s> (still pending) and a later round replaces it once Portkey recovers.</s>
    - <s>during </s><s><b>product update</b></s><s>, defer on cache miss + Portkey failure so existing ShipBob products stay intact until retry.</s>

<toggle heading="h4">
4.1.1.2 Option 2: <code>lastUpdated</code> and <code>lastSynced</code> timestamps (Alternative)

The consumer advances <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8008-9c2a-da522be7a1de/4222efb5-c25a-8087-9af1-001c973d1afd"><code>last_updated_at</code></span> when ShipBob-relevant replica columns change, a successful push advances <code>synced_up_to_at</code> (<code>lastSynced</code>), and a product is pending whenever <code>last_updated_at > synced_up_to_at</code>.

<toggle>
Proposed table structures, if chosen

Same columns as 4.1.1.1 <b>except</b> <code>last_synced_hash</code> and <code>hash_version</code> are omitted (the two monotonic marker columns <code>last_updated_at</code> and <code>synced_up_to_at</code> are required in both options for conditional sync writes).
</toggle>

- <b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8041-97c7-c8c3007a32f2/4222efb5-c25a-80e1-84b2-001c93037698">Pros:</span></b>
  - Less code to write and maintain in v1: no canonical desired-state hasher, <code>hash_version</code>, or customs-description LLM cache table required for correctness.
- <b>Cons:</b>
  - <b>Drift sweep requires a full blind re-push (\~79K ShipBob calls):</b> Consumes shared 150 req/min brand quota and re-invokes the customs LLM on long descriptions (running weekly instead of daily lowers cost to \~79K calls/week with slower drift repair).
  - <b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80c2-9841-dfb5adf7d648/41c2efb5-c25a-802a-97f5-001c1d40bf55">Non-event changes need manual bumps:</span></b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80c2-9841-dfb5adf7d648/41c2efb5-c25a-802a-97f5-001c1d40bf55"> Flipping brand settings or changing request-builder logic requires explicitly bumping </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80c2-9841-dfb5adf7d648/41c2efb5-c25a-802a-97f5-001c1d40bf55"><code>last_updated_at</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80c2-9841-dfb5adf7d648/41c2efb5-c25a-802a-97f5-001c1d40bf55"> (easy to miss when toggling settings in Admin).</span>
  - Extra column-filtering maintenance: Without a desired-state hash, skipping non-ShipBob column edits (e.g. <code>case_measurements</code>) requires maintaining a manual list of ShipBob-relevant columns that can easily go out of sync with the request builder.
- <b>Required engineering work:</b>
  - <b>Monotonic DB timestamp:</b> Advance via <code>GREATEST(now(), last_updated_at + 1us)</code> so host clock skew cannot hide updates.
  - <b>Conditional sync advance:</b> Set <code>synced_up_to_at</code> to the <code>last_updated_at</code> read before the push (<code>WHERE synced_up_to_at < :readValue</code>), never <code>now()</code>, so mid-push edits stay pending.
  - <b>ShipBob-column-only diffing + explicit setting bumps:</b> Only bump <code>last_updated_at</code> when ShipBob-relevant columns change (0.5K–1.4K/day vs. 5.3K–10.1K any-field changes/day), and explicitly bump on setting/code changes.
</toggle>

### 4.2 Push trigger & filtering: Per-brand Debouncer vs. 15m Polling

Shared premise: ShipBob enforces a shared <b>150 req/min/brand</b> rate limit across product, order, inventory, and inbound sync. In both options, one brand-locked job pushes up to <code>K</code> products per run (<code>last_attempt_at ASC NULLS FIRST</code> to avoid <code>5xx</code> head-of-line blocking), stops the round on <code>429</code>, retries <code>5xx</code> without counting failures, and parks + alerts on repeated <code>4xx</code> errors.

#### 4.2.1 Option 1: Per-brand DebouncerJobHandler + in-memory brand hash diff (Recommended)

- <b>How it works:</b>
  - <b>Hop 1 trigger (no sync-table writes):</b> When stored replica fields change (<code>hasRelevantChanges</code>), Hop 1 transactionally publishes <code>TriggerBrandProductSyncJob(brandToken)</code> (via entity listener / <code>JobPublisher</code> job tickets). Hop 1 consumers never touch <code>sync_states</code>.
  - <b>15m per-brand debounce (</b><b><code>Token<BRAND></code></b><b>):</b> <code>TriggerBrandProductSyncJobHandler</code> extends <code>DebouncerJobHandler<..., Token<BRAND>></code> (same pattern as <code>shop-integration</code>'s <code>TriggerBrandProductMatchingJobHandler</code>). Debouncing per brand — rather than per product — is critical because <code>DebouncerJobHandler</code> is <b>leading + trailing</b> (first key runs <code>IMMEDIATE</code>, subsequent arrivals coalesce into one trailing run): per-product debouncing would still fire thousands of immediate jobs on a bulk CSV edit.
  - <b>In-memory hash diff & self-continuation:</b> Under a per-brand <code>GlobalLock</code>, <code>SyncBrandProductsJob(brandToken)</code> cursor-pages the brand's replica rows, computes <code>desired_hash</code> (<code>ContentDigest.SHA_256</code> with the schema version embedded in the hashed input, following <code>SafetyKitPayloadFingerprinter</code>, so no separate <code>hash_version</code> column is needed), and pushes up to <code>K</code> products where <code>desired_hash != last_synced_hash</code>. If <code>> K</code> remain (e.g. onboarding), it schedules the next batch via <code>jobPublisher.delayedPublish</code> + <code>JobRun.done()</code> (matching <code>BrandInventoryAlertDigestJobHandler</code>).
  - <b>Unified entry point:</b> Live edits, onboarding completion (<code>3.3.1</code>), reconnects, resync backfills, and the daily drift sweep all enqueue <code>SyncBrandProductsJob(brandToken)</code>.
- <b>Pros:</b>
  - <b>Proven internal precedent:</b> Reuses <code>shop-integration</code>'s brand debouncer + full-brand pass and <code>SafetyKit</code>'s payload hash skip.
  - <b>Clean M1/M2 boundary & zero Hop 1 upsert contention:</b> M1 consumers stay untouched in M2, avoiding concurrent <code>Product</code> / <code>Option</code> / <code>Preferences</code> unique-key conflicts on <code>sync_states</code>.
  - <b>Leaner schema & single sync check:</b> Drops <code>last_updated_at</code> and watermark logic, relying solely on <code>desired_hash != last_synced_hash</code>.
  - <b>Fast single-product creates:</b> Idle brands run <code>IMMEDIATE</code> (0s wait), largely avoiding the 15-minute <code>STILL_SYNCING_TO_SHIPBOB</code> window on new inbound shipments.
- <b>Cons:</b>
  - <b>Hashes all products of a triggered brand</b> instead of only edited ones — negligible at FBF scale (median \~124 options / <code><1ms</code> CPU; max 5,171 products / \~50ms CPU behind a 15m debounce; \~0.014 CRDB read QPS/day; cursor-paged to cap memory; \$0 infra cost).
  - Requires <code>4.1.1</code> Option 1 (desired-state hash).

<toggle heading="h4">
4.2.2 Option 2: 15-minute polling + custom product-level <code>last_updated_at</code> (Alternative)

- <b>How it works:</b> Hop 1 <code>Txn 1</code> upserts <code>sync_states</code> via encapsulated domain accessors (<code>markDirty</code> advancing <code>last_updated_at</code>, never Hibernate <code>updated_at</code>) when stored fields change; a 15-minute task enqueues one job per eligible brand with <code>last_updated_at > last_sync_started_at</code>, and <code>Txn 2</code> conditionally advances <code>last_sync_started_at</code> (<code>WHERE last_sync_started_at < :readValue</code>).
- <b>Pros:</b>
  - <b>Product-level filtering inside large brands:</b> Hop 2 only reads and hashes products edited since the last sync.
- <b>Cons:</b>
  - <b>Cross-stream Hop 1 writes:</b> All 3 M1 consumers must run <code>INSERT ... ON CONFLICT DO UPDATE</code> on <code>sync_states</code> to maintain <code>last_updated_at</code> across concurrent <code>Product</code> / <code>Option</code> / <code>Preferences</code> events.
  - <b>Extra "mark dirty" plumbing & 15m create wait:</b> Onboarding, daily sweep, and resync backfills must explicitly insert/bump <code>last_updated_at</code> rows (instead of just enqueuing <code>SyncBrandProductsJob(brandToken)</code>), and newly created products wait up to 15 minutes before inbound shipment submission.

```mermaid
flowchart TD
    event["catalogs event"] --> txn1["Txn 1: upsert replica if version is not lower; mark pending if stored fields changed"]
    task["Task every 15 minutes"] --> brandJob["One job per active FBF brand: take brand lease"]
    brandJob --> pick["Pick up to K pending products, least recently attempted first"]
    pick --> read["Read live replica + brand settings, build desired state"]
    read --> compare{"Needs push? hash or timestamps"}
    compare -->|"no"| clear["Conditional write clearing pending"]
    compare -->|"yes"| callShipbob["Call ShipBob outside any DB transaction"]
    callShipbob -->|"success"| txn2["Txn 2: conditional sync write; if stale overlap, re-mark pending"]
    callShipbob -->|"429"| stop["Stop brand round; rest stay pending"]
    callShipbob -->|"4xx / 5xx"| fail["4xx bumps failure_count and parks at limit; 5xx/timeout leaves pending"]
    clear --> next["Next product"]
    txn2 --> next
    fail --> next
```

<toggle>
Step-by-step flow explanation

- <b>Txn 1 — mark pending in the replica write transaction:</b>
  - In <code>onCreatedOrUpdatedEntityBatch</code> (touching CRDB tables only; no SQS jobs or ticketed jobs needed), compare pre-<code>sync(event)</code> column values and bump <code>last_updated_at</code> whenever any stored data column changed (ignoring <code>version</code> / <code>source_version</code>; unstored fields like images do nothing). If scope = all brands (2.2.2), only write <code>fulfillment_product_vendor_sync_states</code> rows for FBF brands.
- <b>15-minute task — select eligible brands:</b> Enqueues one job per brand that has:
  1. Valid ShipBob OAuth credentials (not unlinked, refresh token not expired);
  2. <code>FulfillmentConfigType.PRODUCT_SYNC</code> enabled (the per-brand sync kill-switch in <code>fulfillment_sync_settings</code>, enabled by default at onboarding);
  3. Completed initial import (<code>initial_product_import_completed_at IS NOT NULL</code> under 3.3.1, preventing half-imported catalogs from pushing incomplete products);
  4. At least one pending, non-parked product.
- <b>Per-brand job — pacing, cap </b><b><code>K</code></b><b>, and pick order:</b>
  - ShipBob enforces a shared <b>150 req/min/brand</b> rate limit across product sync, order push, inventory sync, and inbound shipments. The job paces itself to \~1/3 of that budget (e.g. \~50 calls/min) with a wall-time cap (e.g. 10 min) → up to <code>K</code> products per round (a 5,171-product onboarding spreads smoothly across several rounds instead of starving order push).
  - Picks pending products <b>least-recently-attempted first</b> (<code>last_attempt_at ASC NULLS FIRST</code>) to avoid head-of-line blocking behind items hitting transient <code>5xx</code>s; skips incomplete replica products (option arrived before parent product) without counting a failure.
- <b>Handling ShipBob responses:</b>
  - <b>Success (</b><b><code>Txn 2</code></b><b>):</b> Conditionally advance <code>last_sync_started_at</code> (and write <code>last_synced_hash</code> in Option 1), clearing <code>failure_count</code>.
  - <b><code>429</code></b><b> rate-limited:</b> Stop the brand's round immediately; remaining items stay pending for the next 15-minute round.
  - <b><code>5xx</code></b><b> / network timeout:</b> Leave pending without incrementing <code>failure_count</code> (so a ShipBob outage never mass-parks catalog items).
  - <b><code>4xx</code></b><b> business error (e.g. </b><b><code>DuplicateVariantNames</code></b><b>, </b><b><code>VariantHasInventory</code></b><b>):</b> Increment <code>failure_count</code>; once <code>>= threshold</code>, <b>park</b> the product and alert. Un-park automatically in two ways: (1) any new replica edit resets <code>failure_count = 0</code>, and (2) parked items get 1 retry/day in case inventory was cleared on ShipBob.
</toggle>
</toggle>

- <b>Edge case — \~15-minute delay on newly created products:</b>
  <ul>
  <li>
  Order push is unaffected (new products have no warehouse inventory yet), but Faire-side inbound shipment submission (<code>FulfillmentInboundShipmentSubmitter</code>) checks <code>fulfillment_product_vendor_matches</code> and already returns <code>Code.STILL_SYNCING_TO_SHIPBOB</code> when an option lacks a ShipBob ID (<b>no frontend UI change needed</b>).
  </li>
  <li>
  Two lightweight ways to shorten the wait if needed: 

  - lower the task interval via dynamic setting, or
  - <span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41d2efb5-c25a-80c8-9dd7-cb22f30729e9/41c2efb5-c25a-80ca-b6f1-001c3bcf2c03">have </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41d2efb5-c25a-80c8-9dd7-cb22f30729e9/41c2efb5-c25a-80ca-b6f1-001c3bcf2c03"><code>FulfillmentInboundShipmentSubmitter</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41d2efb5-c25a-80c8-9dd7-cb22f30729e9/41c2efb5-c25a-80ca-b6f1-001c3bcf2c03"> asynchronously enqueue the brand's push job when returning </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41d2efb5-c25a-80c8-9dd7-cb22f30729e9/41c2efb5-c25a-80ca-b6f1-001c3bcf2c03"><code>STILL_SYNCING_TO_SHIPBOB</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41d2efb5-c25a-80c8-9dd7-cb22f30729e9/41c2efb5-c25a-80ca-b6f1-001c3bcf2c03">.</span>
    <p>
    (Recommended: scopes extra work to the single brand submitting an inbound shipment rather than polling faster across all brands.)
    </p>
  </li>
  </ul>
- <b>Required engineering work & retired jobs:</b>
  - Build the 15-minute scheduled task + paced per-brand push job (with dynamic settings for interval, pace, cap <code>K</code>, and park threshold), folding soft-deleted option deactivation into desired-state diffing against <code>DbFulfillmentProductVendorMatches</code>.
  - <b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8015-9bc7-e24d998a623c/4212efb5-c25a-8012-91a5-001c413c0072">Retire 4 legacy jobs:</span></b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8015-9bc7-e24d998a623c/4212efb5-c25a-8012-91a5-001c413c0072"> </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8015-9bc7-e24d998a623c/4212efb5-c25a-8012-91a5-001c413c0072"><code>FulfillmentCreateOrUpdateProductJob</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8015-9bc7-e24d998a623c/4212efb5-c25a-8012-91a5-001c413c0072">, </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8015-9bc7-e24d998a623c/4212efb5-c25a-8012-91a5-001c413c0072"><code>FulfillmentEnqueuePushProductsJob</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8015-9bc7-e24d998a623c/4212efb5-c25a-8012-91a5-001c413c0072">, </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8015-9bc7-e24d998a623c/4212efb5-c25a-8012-91a5-001c413c0072"><code>FulfillmentPushProductsJob</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8015-9bc7-e24d998a623c/4212efb5-c25a-8012-91a5-001c413c0072">,</span> and <code>FulfillmentDeactivateVendorVariantJob</code> (<code>FulfillmentResyncBrandProductsBackfill</code> simplifies to marking brand products pending) → <i><u>need to co-ordinate before these jobs are retired and make sure the sync works for prepacks</u></i>

### 4.3 Correctness & concurrency guarantees

- <b>Impact of 4.2 choice:</b> Both 4.2 options use a per-brand <code>GlobalLock</code> to serialize pushes per brand, eliminating <code>attempt_count</code> and <code>last_completed_attempt</code> fencing. Under <b>4.2 Option 1 (per-brand </b><b><code>DebouncerJobHandler</code></b><b>, recommended)</b>, idempotent <code>desired_hash != last_synced_hash</code> checks also eliminate <code>Txn 1</code> pending marks and <code>Txn 2</code> watermark (<code>last_sync_started_at</code>) fencing — those apply only to <b>4.2 Option 2</b>.
- <b>Idempotent full-state pushes (no ordering needed):</b> Every push reads live replica rows and sends the complete desired product state; duplicate creates recover via existing SKU lookup on <code>ProductAlreadyExists</code> in <code>FulfillmentProductService.createVendorProduct</code>.
- <b>Atomic pending mark & durable retry:</b> <code>Txn 1</code> writes the replica row and <code>fulfillment_product_sync_states</code> pending mark together; stopped or crashed rounds simply leave items pending in CRDB rather than relying on SQS retries/DLQs.
- <b>Fence, not lease, guarantees convergence:</b> ShipBob calls have a 20s socket timeout and a push makes multiple calls, so a brand lease can expire mid-push and no DB lock is held across HTTP calls. Correctness relies on <code>Txn 2</code>'s conditional update + <code>attempt_count</code>: any stale or overlapping run re-marks the product pending (and sets <code>last_synced_hash = null</code> in Option 1) so the next round re-pushes the latest state.
- <b>Two-transaction write recovery & two create-path fixes:</b> <code>FulfillmentProductVendorMatchWriter</code> commits ShipBob ID mappings in its own <code>callPrimary</code> before <code>Txn 2</code> updates <code>fulfillment_product_sync_states</code>; crashing in between safely retries next round once we fix two existing gaps: (1) if a create recovered via <code>ProductAlreadyExists</code> is missing variants, follow up with an update before recording sync; (2) treat tester product <code>ProductAlreadyExists</code> in <code>ShipbobProductClient</code> (currently a warning) as a failed push.

<toggle>
Concurrency overlap scenarios & typical end-to-end cases

- <b>Concurrency overlap details:</b>
  - <b>Stale run after lease expiry:</b> If Run A stalls past the lease and Run B commits <code>v2</code> first, Run A's conditional update (<code>WHERE synced_up_to_at < v1</code>) matches 0 rows → Run A re-marks pending (and clears <code>last_synced_hash</code>) in the same transaction so the next round overwrites ShipBob back to <code>v2</code>.
  - <b>Simultaneous in-flight reordering:</b> If Run A and Run B are in flight together and land on ShipBob in reverse order of their DB commits, <code>attempt_count</code> / <code>last_completed_attempt</code> detects the overlap and leaves the product pending (clearing <code>last_synced_hash</code>) for a clean re-push next round.
  - <b>Accepted residual window:</b> A process stalls past the lease, lands a stale HTTP request on ShipBob after a newer run finished, and crashes before writing to CRDB (repaired by periodic sweep in Option 2, or on next product edit in Option 1).
- <b>Typical business flows:</b>
  - <b>Adding an option to an existing product:</b> Desired state gains a variant and creates it on ShipBob, fixing today's onboarding/reconnect skip bug (<code>FD-307169</code>).
  - <b>Soft-deleting an option vs. missing barcode:</b> Only <code>SOFT_DELETED</code> options are deactivated against <code>DbFulfillmentProductVendorMatches</code> (filtering <code>prepack_recipe IS NULL</code> so ShipBob Prepacks rows are never touched); when the barcode-only setting is on, unbarcoded active options are omitted without deactivating existing warehouse inventory (preserving <code>FulfillmentProductService.handleProductUpdates</code>). Whole-product deletion remains an open product question.
  - <b>Reconnect / toggle FBF:</b> Reconnecting clears <code>last_synced_hash</code> to force a full re-push (and clears non-prepack vendor matches — filtering <code>prepack_recipe IS NULL</code> — if <code>vendorChannelId</code> changed to a new ShipBob account); <code>401</code> or turning off <code>PRODUCT_SYNC</code> halts pushes while Hop 1 keeps replicating.
</toggle>

## 5. Rollout & Milestones

Prerequisite: align on the open engineering decisions in Section 0 (generic async republish direction in 3.3.1 is aligned with <code>#service-catalogs</code>; exact event/job contract will be confirmed in the <code>M1.1</code> PR).

1. <b>Milestone 1: replicate selected data scope into shipping (no change to push).</b>
   - Ship 6 normalized CRDB replica tables (3.1), the generic <code>StartNamedEntityBackfill</code> RPC + Backfila + <code>catalogs</code> brand filters (3.3.1), replica consumers (gated by default-off <code>ENABLE_SHIPPING_PRODUCT_REPLICATION_261202</code>), and initial import trigger/seed Backfila (3.3) with zero production reads.
   - Run comparison backfill against <code>listProducts</code> (all \~240 FBF brands, plus a sample of non-FBF brands if Data Scope Option 2 is chosen), counting diffs in 3 buckets:
     - <i>replica behind</i> → lower version; resolves automatically.
     - <i>same version, different data</i> → mapping bugs or missing event fields; log field-level diffs.
     - <i>different option name rule</i> → expected if standardizing on <code>event.name</code> / translated event fields (3.2).
   - <b>Exit gate:</b> <i>same version, different data</i> is near zero, and the option-name rule is settled before Milestone 2 pushes to ShipBob.

   <toggle>
   Proposed ticket / PR breakdown (assuming Recommended Option 1)

   - <b><code>M1.1</code></b><b> </b><b><code>[platform + catalogs]</code></b><b> Named Filtered Event Backfill RPC & </b><b><code>catalogs</code></b><b> brand filters</b> (6-PR stack [#339344](https://github.com/Faire/backend/pull/339344)–[#339384](https://github.com/Faire/backend/pull/339384); see [M1.1 Design Sketch](https://app.notion.com/p/4312efb5c25a80669745eee868634206)) → add config-aware <code>primaryKeyHibernateName(config)</code> (<code>backfila/client</code>), <code>NamedEventBackfillFilter</code> registry + <code>TokenNamedPublishableEntityBackfill</code> + <code>excludedConsumerNames</code> passthrough (<code>core-events</code>), self-targeted <code>EventBackfill.StartNamedEntityBackfill</code> RPC (<code>misk-core</code>), <code>idx_brand_token__product_option_token</code> on <code>product_option_fulfillment_preferences</code>, <code>BrandBackfillFilterParams</code> proto, and 3 <code>catalogs</code> brand filters (<code>BRAND_NON_DELETED_PRODUCTS</code>, <code>BRAND_PRODUCT_OPTIONS</code>, <code>BRAND_FULFILLMENT_PREFERENCES</code>).
   - <b><code>M1.2</code></b><b> </b><b><code>[shipping][db]</code></b><b> Add CRDB migrations for 6 replica tables</b> (merged [#334339](https://github.com/Faire/backend/pull/334339)) → CockroachDB <code>.sqm</code> migrations + indexes for <code>products</code>, <code>product_options</code> (with <code>global_trade_item_number</code>), <code>product_option_prices</code>, <code>product_option_variations</code>, <code>product_option_fulfillment_preferences</code>, and <code>product_option_fulfillment_barcodes</code> (no <code>product_option_case_measurements</code> and no <code>initial_product_import_completed_at</code>).
   - <b><code>M1.3</code></b><b> </b><b><code>[shipping]</code></b><b> Add </b><b><code>DbShippingProduct*</code></b><b> replicated entities, FBF brand cache & event consumers</b> (merged [#338482](https://github.com/Faire/backend/pull/338482), [#338505](https://github.com/Faire/backend/pull/338505), [#338540](https://github.com/Faire/backend/pull/338540) + open stack [#342816](https://github.com/Faire/backend/pull/342816)–[#334352](https://github.com/Faire/backend/pull/334352)) → add default-off <code>ENABLE_SHIPPING_PRODUCT_REPLICATION_261202</code>, <code>FbfBrandReplicationCache</code> (<code>unlinked_at IS NULL</code> & non-<code>UNKNOWN</code> vendor) + automatic post-commit <code>FbfBrandReplicationCacheHibernateListener</code>, register all 6 CRDB-only entities in <code>ShippingProductReplicationEntitiesModule</code> + <code>ShippingCatalogsEntitiesModule</code>, and wire the 3 <code>BatchReplicatedEntityEventConsumer</code>s with batch <code>preFilter</code>, default parent <code>sourceVersion</code> advancement, child-level <code>hasRelevantChanges</code>, 25-token transaction chunking, and <code>NON_CRITICAL</code> priority during dark mirroring.
   - <b><code>M1.4</code></b><b> </b><b><code>[shipping]</code></b><b> Wire FBF onboarding </b><b><code>StartNamedEntityBackfill</code></b><b> trigger & throttled \~240-brand seed Backfila</b> (depends on <code>M1.1</code> + <code>M1.3</code>) → from <code>ShipbobOnboardingService.handleOauthCallback</code> (via retryable async job), call <code>EventBackfill.StartNamedEntityBackfill</code> for the 3 <code>catalogs</code> filters with <code>BrandBackfillFilterParams</code> and <code>excludedConsumerNames</code> (skipping legacy ShipBob push consumers; cache invalidation is already automatic via Hibernate listener), plus add a rate-paced <code>shipping</code> Backfila calling the same RPC across existing linked FBF brands (batching up to 20 <code>brandTokens</code>/call; ensure <code>ENABLE_SHIPPING_PRODUCT_REPLICATION_261202</code> is on first).
   - <b><code>M1.5</code></b><b> </b><b><code>[shipping]</code></b><b> Add replica-vs-</b><b><code>listProducts</code></b><b> parity comparison backfill</b> (depends on <code>M1.4</code>) → compare all 6 replica tables (USA wholesale price from <code>product_option_prices</code>, ordered variations + <code>type</code>, ordered barcodes; excluding <code>case_measurements</code>) for linked, enabled FBF brands across the 3 buckets (<i>replica behind</i>, <i>same version, different data</i>, <i>different option name rule</i>) to clear the Milestone 1 exit gate.
   </toggle>
2. <b>Milestone 2: sync state and scheduled push.</b>
   - Ship <code>fulfillment_product_vendor_sync_states</code> (4.1), change detection (4.1.1), 15-minute task, and paced per-brand job (4.2).
   - <b>Shadow mode first:</b> Log what each round would push while legacy jobs keep pushing, using a separate shadow sync marker so each round logs incremental diffs rather than repeating the full backlog.
   - <b>Brand-by-brand cutover:</b> Per-brand flag enables scheduled push and stops legacy job handlers at <i>run time</i> (guarding against already-queued SQS jobs); flipping it off rolls back immediately, and a second per-brand flag forces push regardless of change detection.
   - <b>Retire legacy jobs:</b> Once 100% of brands cut over, turn the 4 retired job handlers (4.2) into no-ops for 14 days to drain queues/DLQs, then delete them.

   <toggle>
   Cutover baseline choice at brand switch (to decide)

   - <b>Option (a) Record baseline for non-barcode brands:</b> Seed <code>last_synced_hash</code> / <code>synced_up_to_at</code> at switch for brands with barcode sync off (assuming ShipBob is already in sync), while leaving barcode-enabled brands un-baselined to push once.
   - <b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-801c-a0d0-c447845a421e/41c2efb5-c25a-8015-9a1c-001cc6623bc6">Option (b) No baseline (push all \~79K products once):</span></b><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-801c-a0d0-c447845a421e/41c2efb5-c25a-8015-9a1c-001cc6623bc6"> Leave initial sync state empty for every brand so all \~79K products push once across paced rounds during brand-by-brand rollout → repairs pre-existing ShipBob drift up front, at the cost of one redundant update per unchanged product and surfacing latent </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-801c-a0d0-c447845a421e/41c2efb5-c25a-8015-9a1c-001cc6623bc6"><code>4xx</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-801c-a0d0-c447845a421e/41c2efb5-c25a-8015-9a1c-001cc6623bc6"> errors (e.g. </span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-801c-a0d0-c447845a421e/41c2efb5-c25a-8015-9a1c-001cc6623bc6"><code>DuplicateVariantNames</code></span><span discussion-urls="discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-801c-a0d0-c447845a421e/41c2efb5-c25a-8015-9a1c-001cc6623bc6">) at cutover.</span>
     <p>
     (Recommended: per-brand cap <code>K</code> and brand-by-brand cutover spread the \~79K pushes smoothly, repair pre-existing drift, and avoid splitting logic by barcode setting.)
     </p>
   </toggle>

   <toggle>
   Proposed ticket / PR breakdown (assuming Recommended Option 1)

   - <i>Note: Under Recommended 4.2 Option 1, </i><i><code>M2.1</code></i><i> consolidates </i><i><code>synced_up_to_at</code></i><i>/</i><i><code>last_synced_at</code></i><i> into </i><i><code>last_sync_started_at</code></i><i> and omits </i><i><code>last_updated_at</code></i><i>, </i><i><code>hash_version</code></i><i> (embedded in the hash input), </i><i><code>attempt_count</code></i><i> / </i><i><code>last_completed_attempt</code></i><i>, </i><i><code>last_failure_reason</code></i><i>, and the out-of-scope AI cache table; </i><i><code>M2.3</code></i><i> swaps </i><i><code>Txn 1</code></i><i> sync-table writes for </i><i><code>TriggerBrandProductSyncJobHandler</code></i><i> (</i><i><code>DebouncerJobHandler<..., Token<BRAND>></code></i><i>); and </i><i><code>M2.4</code></i><i> implements </i><i><code>SyncBrandProductsJob</code></i><i> (in-memory hash diff + </i><i><code>delayedPublish</code></i><i> continuation + daily sweep).</i>
   - <b><code>M2.1</code></b><b> </b><b><code>[shipping][db]</code></b><b> Add CRDB migration for </b><b><code>fulfillment_product_vendor_sync_states</code></b> (M2 stack PR 1) → per-<code>(vendor, product)</code> lean sync state columns (<code>brand_token</code>, <code>last_synced_hash</code>, <code>last_sync_started_at</code>, <code>last_attempt_at</code>, <code>failure_count</code>, <code>last_failed_hash</code>; omits <code>last_updated_at</code>, <code>hash_version</code>, <code>attempt_count</code>, <code>last_completed_attempt</code>, <code>last_failure_reason</code>, and out-of-scope AI customs cache table).
   - <b><code>M2.2</code></b><b> </b><b><code>[shipping]</code></b><b> Build </b><b><code>FulfillmentProduct</code></b><b> / </b><b><code>FulfillmentItem</code></b><b> 6-table mapper, desired-state hasher & create-path fixes</b> (M2 stack PR 2, depends on <code>M1.3</code> + <code>M2.1</code>) → vendor-agnostic mapper joining all 6 replica tables (selecting <code>country == Country.USA</code> from <code>product_option_prices</code>, preserving tester pricing exception, ordering variations & barcodes by <code>ordering ASC</code>), version-prefixed SHA-256 desired-state hash (<code>ContentDigest.SHA_256</code>), and the two <code>ProductAlreadyExists</code> fixes (4.3).
   - <b><code>M2.3</code></b><b> </b><b><code>[shipping]</code></b><b> Wire per-brand </b><b><code>TriggerBrandProductSyncJobHandler</code></b><b> (</b><b><code>DebouncerJobHandler</code></b><b>) & upgrade consumer priority</b> (M2 stack PR 3, depends on <code>M2.2</code>) → decide whether to filter Hop 1 business-column changes before enqueuing <code>TriggerBrandProductSyncJob(brandToken)</code> (since M1.3 parent rows advance <code>sourceVersion</code> unconditionally) or absorb via the 15m brand debouncer; evaluate upgrading the 3 replica consumers from <code>NON_CRITICAL</code> to <code>@EndpointPriority(Priority.CRITICAL)</code> before production reads; simplify <code>FulfillmentResyncBrandProductsBackfill</code> to enqueuing <code>SyncBrandProductsJob(brandToken)</code>.
   - <b><code>M2.4</code></b><b> </b><b><code>[shipping]</code></b><b> Implement </b><b><code>SyncBrandProductsJob</code></b><b> (in-memory hash diff, shadow + cutover flags, daily sweep) & inbound async enqueue</b> (M2 stack PR 4, depends on <code>M2.3</code>) → cursor-paged in-memory hash diff under per-brand serialization, paced rounds (cap <code>K</code>, <code>last_attempt_at ASC NULLS FIRST</code>, <code>429</code> stop, <code>5xx</code> retry, <code>4xx</code> park with <code>last_failed_hash</code> auto-unpark, <code>delayedPublish</code> continuation), daily local CRDB hash sweep, shadow logging, per-brand runtime cutover flag, and async push enqueue from <code>FulfillmentInboundShipmentSubmitter</code> on <code>STILL_SYNCING_TO_SHIPBOB</code>.
   - <b><code>M2.5</code></b><b> </b><b><code>[shipping][cleanup]</code></b><b> No-op and delete the 4 retired push/deactivation jobs</b> (standalone cleanup PR after 100% cutover + 14-day queue drain, coordinated with ShipBob Prepacks to ensure prepack product sync is covered) → remove <code>FulfillmentCreateOrUpdateProductJob</code>, <code>FulfillmentEnqueuePushProductsJob</code>, <code>FulfillmentPushProductsJob</code>, and <code>FulfillmentDeactivateVendorVariantJob</code>.
   </toggle>
3. <b>Milestone 3: move remaining catalogs reads and clean up.</b>
   - Switch inventory sync, bundle inventory sync, order-push brand lookup, and inbound shipment submit checks (with catalogs fallback on miss) to read the local replica brand by brand (case measurements sync stays on <code>listProducts</code> unless a <code>product_option_case_measurements</code> replica table is added in M3).
   - Remove legacy <code>listProducts</code> data reads and dead push code (keeping only <code>getProductOptionFulfillmentStrategies</code> in inventory sync — token-only <code>listProducts</code> pagination is no longer needed under 3.3.1).

   <toggle>
   Proposed ticket / PR breakdown

   - <b><code>M3.1</code></b><b> </b><b><code>[shipping]</code></b><b> Switch background sync jobs to read local replica</b> (M3 stack PR 1) → migrate inventory sync and bundle inventory sync off <code>listProducts</code> brand by brand (keeping <code>getProductOptionFulfillmentStrategies</code>). For case measurements sync (24h task), decide whether to add a dedicated <code>product_option_case_measurements</code> replica table as a local diff basis or keep reading <code>catalogs</code> <code>listProducts</code> (<code>case_measurements</code> was excluded from M1.2; do not call <code>updateProduct</code> unconditionally without a diff basis).
   - <b><code>M3.2</code></b><b> </b><b><code>[shipping]</code></b><b> Switch order-push brand lookup & inbound submit checks, then remove legacy </b><b><code>listProducts</code></b><b> reads</b> (M3 stack PR 2, depends on <code>M3.1</code>) → read replica with catalogs fallback on miss during rollout, then delete all dead <code>listProducts</code> data-mapping and push paths.
   </toggle>

<page url="https://app.notion.com/p/40e2efb5c25a800daf82dba6e7e1d37e">
Product Replication to Shipping Eng Design Doc (Legacy)
</page>

<p />

<p />

<page url="https://app.notion.com/p/4312efb5c25a80669745eee868634206">
\[M1.1\] Named Filtered Event Backfill RPC (core-events + Backfila)
</page>

<p />

<page url="https://app.notion.com/p/43e2efb5c25a8038ae56de81b3ac5c8a">
Handoff
</page>
</content>
</page>
