Here is the result of "fetch" for the Page with URL https://app.notion.com/p/40e2efb5c25a800daf82dba6e7e1d37e as of 2026-11-09T16:05:59.899Z:
<page url="https://app.notion.com/p/40e2efb5c25a800daf82dba6e7e1d37e">
<page-discussions discussion-count="11" url="pageDiscussions://40e2efb5-c25a-800d-af82-dba6e7e1d37e">
<example-discussions>
<discussion id="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/6ed8d4c4-7d16-402f-9a7f-aa91727f4bf9/40f2efb5-c25a-8032-a373-001c486eb3d5" comment-count="1" resolved="false" type="comment" context="inline" text-context="TL;DR">
<comment id="40f2efb5-c25a-809b-ba86-001d9d51768a" url="https://app.notion.com/p/40e2efb5c25a800daf82dba6e7e1d37e?d=40f2efb5c25a8032a373001c486eb3d5&amp;pvs=42#6ed8d4c47d16402f9a7faa91727f4bf9" user-url="user://def5e447-9c5d-40da-842f-4949ff07970e/ben.klassen@faire.com" datetime="2026-11-05T19:07:32.479Z">It seems like this proposal is against the [explicit boundaries of the shipping service](/p/15f2efb5c25a80d58fe2e0bfe0223ae9?pvs=25#15f2efb5c25a8094b9c8c5693b51daa3). Is there a reason that this proposal doesn’t consider putting the product sync integration in the orders or catalogs service?</comment>
</discussion>
<discussion id="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/40e2efb5-c25a-800d-af82-dba6e7e1d37e/40f2efb5-c25a-8147-b715-001cf1435592" comment-count="1" resolved="false" type="comment" context="page">
<comment id="40f2efb5-c25a-8114-959d-001d0da3d404" url="https://app.notion.com/p/40e2efb5c25a800daf82dba6e7e1d37e?d=40f2efb5c25a8147b715001cf1435592&amp;pvs=42" user-url="user://3a4d872b-594c-8105-b2ad-00026d562e61/ben.cassell@faire.com" datetime="2026-11-05T16:59:23.796Z">Worth looping in a few people before wider review: the shipping CockroachDB migration owners (data placement and the CRDB replica pattern, i.e. <code>ShippingReplicatedTable</code> + <code>CrdbBatchReplicatedExposedEntityEventConsumer</code>), the catalogs owners (name fields, and the extra <code>listProducts</code> load during milestone 1), and Chinmaya Nathany (ShipBob sync behaviour). Happy to make intros.</comment>
</discussion>
<discussion id="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/a2fed009-dc07-4420-9fcc-e23551f0a43d/40f2efb5-c25a-8036-a155-001c8fafa204" comment-count="1" resolved="false" type="comment" context="inline" text-context="Shipping i...to ShipBob">
<comment id="40f2efb5-c25a-8091-a4b9-001d29f1b080" url="https://app.notion.com/p/40e2efb5c25a800daf82dba6e7e1d37e?d=40f2efb5c25a8036a155001c8fafa204&amp;pvs=42#a2fed009dc0744209fcce23551f0a43d" user-url="user://def5e447-9c5d-40da-842f-4949ff07970e/ben.klassen@faire.com" datetime="2026-11-05T19:11:12.254Z">Why is this in the shipping service? Seems like this should be <code>catalogs</code>. Product sync can be in a different service that the one that does shipment management</comment>
</discussion>
</example-discussions>

</page-discussions>

<ancestor-path></ancestor-path>
<properties>
{"title":"Product Replication to Shipping Eng Design Doc"}
</properties>
<iconMetadata>null</iconMetadata>
<content>
<table-of-contents color="gray" />

<toggle heading="h2">
<span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/6ed8d4c4-7d16-402f-9a7f-aa91727f4bf9/40f2efb5-c25a-8032-a373-001c486eb3d5">TL;DR</span>

<ul>
<li>
Linear: 
</li>
</ul>

<unknown url="https://app.notion.com/p/40e2efb5c25a800daf82dba6e7e1d37e#4102efb5c25a8051bea3f3eb0c67ef07" alt="external_object_instance" />

- <b>What:</b> Keep a local replica of FBF-relevant product data in shipping, written from catalogs events. The ShipBob push job only carries a product token: at run time it reads the replica, builds the desired ShipBob state, and compares it against the hash of the last successful push. It only calls ShipBob when they differ. On top of that, a daily reconciler re-pushes products that never synced successfully.
- <b>Why:</b> Today every change triggers a ShipBob push, stale snapshots carried by jobs can overwrite newer data, option names come from inconsistent sources, failed pushes can only be fixed by a manual resync, and both the push and the three scheduled jobs depend on live reads from catalogs.
- <b>Milestones:</b>
  1. Ship the hash and the sync state table, while still reading data from <code>listProducts</code>.
  2. Build the replica, validate it against the M1 results, then cut over to the replica brand by brand.
  3. Ship the daily reconciler.

General proactive rate limiting for ShipBob is out of scope / stretch goal.
</toggle>

<toggle heading="h2">
Background

<span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/a2fed009-dc07-4420-9fcc-e23551f0a43d/40f2efb5-c25a-8036-a155-001c8fafa204">Shipping is responsible for syncing FBF brands' products to ShipBob</span>. Today shipping doesn't store any product data:

- Three consumers (<code>ProductEventConsumer</code>, <code>ProductOptionEventConsumer</code>, <code>ProductOptionFulfillmentPreferencesEventConsumer</code>) listen to catalogs events and publish one <code>FulfillmentCreateOrUpdateProductJob</code> per event.
- The job takes a per-product lock (<code>productSyncLockName</code>), calls <code>listProducts</code> to fetch the data, and then pushes to ShipBob. Jobs triggered by option events and barcode events only push the options in the event, not the whole product (<code>FulfillmentProductService.handleProductUpdates</code>).
- Shipbob → Catalogs: Inventory sync (every 30 minutes), bundle inventory sync (every hour), and case measurements sync (every 24 hours) page through every product of every FBF brand.

This setup has a few problems:

1. <b>Every change pushes to ShipBob.</b> Shipping doesn't remember what it last pushed, so changes ShipBob doesn't care about (images, retail price, etc.) still cost a ShipBob call.
2. <b>Stale data can overwrite newer data.</b> Jobs from option events and barcode events carry the event snapshot, and <code>FulfillmentProductService.handleProductUpdates</code> prefers the snapshot when merging. If a job is delayed (by a 429 or anything else) or runs out of order with a later job, it overwrites newer values on ShipBob with the stale snapshot. Manual resync has the same problem, since it fetches data at enqueue time.
3. <b>Option names come from inconsistent sources.</b> The option event path uses <code>event.name</code> (the raw DB value, truncated to 191 characters), while every other path uses <code>displayName</code> (the translated value). For non-English or very long option names, the name on ShipBob flips back and forth depending on which event fired last.
4. <b>No sync state and no automatic reconciliation.</b> After a failed push or a setting flip, ShipBob just stays stale until someone manually runs <code>FulfillmentResyncBrandProductsBackfill</code>. For example, while <code>ENABLE_FULFILLMENT_BARCODES_SHIPBOB_SYNC_260514</code> is off, barcode events are dropped; turning the setting on doesn't produce any event, so barcodes that were already filled in never reach ShipBob on their own.
5. <b>Heavy read dependency on catalogs.</b> Every event, every push, and all three scheduled jobs call <code>listProducts</code>. When catalogs is unavailable, all of them stop.
</toggle>

<toggle heading="h2">
Goals and non-goals

<b>Goals:</b>

- Only push changes ShipBob cares about.
- Have a single source for what we push, so it can't be overwritten by stale data.
- Track sync state per product, so products that failed to sync are found and re-pushed automatically.
- Shipping's push and scheduled jobs no longer <b>read</b> from catalogs. The parts of the scheduled jobs that write back to catalogs (e.g. inventory counts) still depend on catalogs.

<b>Non-goals / stretch:</b>

- General proactive rate limiting for ShipBob. The onboarding push and manual resync already hit the limit today ([#255329](https://github.com/faire/backend/pull/255329)). That's unrelated to the replica and will be tracked in a separate ticket.
- Unlisting products on ShipBob when a brand turns off FBF. This is a product decision; see open questions.
- Changing the logic of order push or inventory sync themselves.
</toggle>

<toggle heading="h2">
Considerations

- <i>ShipBob's rate limit is per brand account and shared across all endpoints:</i> 150 requests per minute, shared by product sync, order push, inventory sync, and receiving orders. When a bulk product push uses up the quota, order push also gets 429s and is delayed.
- <i>Events only carry a snapshot of a single entity:</i> all three events carry a <code>version</code> (from the Hibernate <code>@Version</code> on the catalogs table, incremented on every update), but none of them has the translated option name.
- <i>Events are delivered at least once and can arrive out of order:</i> Kafka only guarantees ordering within a partition, and events that fail to consume go to an SQS retry queue, where they can be consumed after later events.
- <i>Setting and FBF status changes don't produce events:</i> shipping isn't notified when the barcode setting, default packaging, default return settings, or <code>PRODUCT_SYNC</code> change.
- <i>We can't call ShipBob inside a transaction:</i> pushing and writing sync state can't be in the same DB transaction.
- <i>ShipBob has no notion of versions:</i> the best we can guarantee is that the last push sends the latest state. We can't do conditional writes on the ShipBob side.
</toggle>

<toggle heading="h2">
<span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/36e8f20c-a8f5-4b45-b296-b9c5a14a4151/4102efb5-c25a-8032-b401-001c2d3e932b">Proposed Solution</span>

### Overall architecture

```mermaid
flowchart LR
    catalogs["catalogs"] -->|"event snapshot + version"| replica["shipping local replica"]
    replica -->|"read"| pushJob["push job: token only"]
    syncState["sync state table: lastSyncedHash"] <-->|"compare, write after successful push"| pushJob
    pushJob -->|"push only if hash differs"| shipbob["ShipBob"]
    replica -->|"read"| otherJobs["inventory, bundle, case measurements sync"]
    replica -->|"read"| reconciler["daily reconciler"]
    syncState -->|"read"| reconciler
    reconciler -->|"enqueue jobs for products whose hash differs"| pushJob
```

The flow has two hops:

- <b>Hop 1: catalogs to replica.</b> The consumers still listen to the three catalogs events, but write the event snapshot straight into the replica instead of calling <code>listProducts</code>. Receiving events doesn't add load on catalogs; the real load comes from RPCs like <code>listProducts</code>.
- <b>Hop 2: replica to ShipBob.</b> The push job only carries a product token. At run time it reads the replica, builds the desired ShipBob state, and compares it with the hash of the last successful push. It only pushes when they differ.

### Replica

We add three replica tables, one per event stream: products, product options, and fulfillment preferences. Each extends <code>DbReplicatedEntity</code>, has <code>version</code> and <code>sourceVersion</code>, and is written by <code>BatchReplicatedEntityEventConsumer</code>. We also add a per-product sync state table. The replica tables are only written by the consumers (and the initial import); the sync state table is only written by the push job.

#### Data model

The fields cover everything the ShipBob push and the three scheduled jobs need, and all of them are already in the corresponding events. We'll check the final field list against the event definitions one by one during implementation.

- <b>Product replica:</b> catalogs source table <code>products</code> (<code>DbCatalogProduct</code>).
- <b>Product option replica:</b> catalogs source table <code>product_options</code> (<code>DbCatalogProductOption</code>).
- <b>Fulfillment preferences replica:</b> catalogs source table <code>product_option_fulfillment_preferences</code> (<code>DbCatalogProductOptionFulfillmentPreferences</code>).
- <b>Sync state table:</b> a regular <code>TimeStampedDbEntity</code>, not a replicated entity.
  - <code>fulfillment_vendor</code> and <code>product_token</code>: together the unique key, consistent with <code>DbFulfillmentProductVendorMatches</code>, so we don't need to change the table if we add another fulfillment vendor later.
  - <code>brand_token</code>: indexed, since the reconciler scans by brand and reconnecting clears hashes by brand.
  - <code>last_synced_hash</code>: the hash of the desired state from the last successful push. Null means it has never been pushed successfully, or it was cleared on purpose.
  - <code>hash_version</code>: the version of the hashing algorithm.
  - <code>last_synced_at</code>, <code>last_failure_reason</code>, <code>failure_count</code>: failure fields are cleared after a successful push. useful for daily reconciliation (e.g. for those products that have failure\_count ≥ threshold, stop retrying).

#### "Event snapshot + version" keeps out-of-order events from overwriting the replica

- The current approach of "calling <code>listProducts</code> inside the job" doesn't strictly guarantee we write the latest data either, it just does most of the time: if two jobs fetch one after another, the one that fetched first can still write last. What actually solves ordering is the version.
- The framework only writes when the event's version is not lower than the <code>sourceVersion</code> in the replica, which takes care of both out-of-order and duplicate delivery.
- Event versions can skip numbers: catalogs reads the entity's current state when publishing, so several consecutive updates can collapse into a single event. The replica only compares versions; it doesn't need them to be contiguous.
- The event snapshot and <code>listProducts</code> return the same <code>version</code> (both come from <code>@Version</code> on the catalogs table), so the two sources can be mixed: <code>listProducts</code> for the initial import, events for ongoing updates.

#### A few conventions

- <b>Scope:</b> we store brands that <i>have a ShipBob credential record</i>, not brands that <i>are currently FBF</i>. FBF status is only checked at push time. That way, when a brand turns FBF off and back on, the replica is already up to date and doesn't need to be re-imported.
- <b>Not gated by settings:</b> barcodes are stored in the replica regardless of the setting. Settings are only read when building the desired ShipBob state, same as what <code>ShipbobProductRequestFactory</code> does today.
- <b>Shipping does the initial import itself:</b> for each brand, page through <code>listProducts</code> (250 products per page) and <code>getProductOptionFulfillmentPreferences</code>, and write the results with their versions into the replica. The import follows the same version rule as event writes, so events arriving during the import won't be overwritten, and won't overwrite the imported data either. We don't push a brand from the replica until its import is done.
  - We don't use catalogs' <code>PublishableEntityBackfill</code> to re-publish events: it publishes to the topics, so every subscriber of <code>products</code> and <code>product-options</code> would receive them, not just shipping. The replica only covers brands with ShipBob credentials, so it's enough for shipping to import on its own, and the blast radius stays inside shipping.
  - The same import job is also used for: brands onboarding to FBF for the first time, repairing the replica when it diverges from catalogs, and recovering after shipping has been down longer than the Kafka retention.
  - A full import runs brand by brand with limited concurrency, so we don't hit catalogs with a burst of <code>listProducts</code> calls.

### Push

- <b><span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/57baf531-d02f-4af1-8e65-e0895b6b767c/40f2efb5-c25a-8150-bdef-001cf703b050">The job only carries a token, and is published inside the replica write transaction.</span></b><span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/57baf531-d02f-4af1-8e65-e0895b6b767c/40f2efb5-c25a-8150-bdef-001cf703b050"> In the framework's </span><span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/57baf531-d02f-4af1-8e65-e0895b6b767c/40f2efb5-c25a-8150-bdef-001cf703b050"><code>onCreatedOrUpdatedEntityBatch</code></span><span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/57baf531-d02f-4af1-8e65-e0895b6b767c/40f2efb5-c25a-8150-bdef-001cf703b050">, we publish push jobs only for products whose entities were actually written. Shipping has job tickets enabled (</span><span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/57baf531-d02f-4af1-8e65-e0895b6b767c/40f2efb5-c25a-8150-bdef-001cf703b050"><code>useTickedJobsInStagingAndProd = true</code></span><span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/57baf531-d02f-4af1-8e65-e0895b6b767c/40f2efb5-c25a-8150-bdef-001cf703b050"> in </span><span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/57baf531-d02f-4af1-8e65-e0895b6b767c/40f2efb5-c25a-8150-bdef-001cf703b050"><code>ShippingModule</code></span><span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/57baf531-d02f-4af1-8e65-e0895b6b767c/40f2efb5-c25a-8150-bdef-001cf703b050">), so a job published inside a read-write transaction only runs after the transaction commits, and never runs if it rolls back. All push paths (event-triggered, brand onboarding, resync, daily reconciler) share the same job.</span>
- <b>Read the replica at run time, no snapshot.</b> By the time the job runs, the replica can only be the same or newer, so carrying a snapshot doesn't buy us anything. It also makes replaying jobs from the DLQ useless, and freezes the setting state at enqueue time.
- <b>Reuse the existing lock.</b> <code>productSyncLockName</code> makes sure only one push runs for a given product at a time. The brand onboarding push (<code>FulfillmentPushProductsJobHandler</code>) doesn't take this lock today and needs to.
- <b>Hash the desired ShipBob state.</b> Using the same logic as the request builders, we produce a canonical desired state: no ShipBob IDs, options and barcodes sorted, tester products included. We hash that, and the hash carries a version.
- <b>Only write the hash after a successful push.</b> Push outside of any transaction first; on success, open a very short transaction to write <code>lastSyncedHash</code>. On failure, don't write it. Every path treats a null <code>lastSyncedHash</code> as different from the desired state.
- <b>Skip non-FBF brands.</b> The job checks FBF status first and skips non-FBF brands without writing a hash, so the difference is still picked up if the brand onboards again.

#### Why pushes for the same product don't need to be ordered

- Every push reads the current replica state and sends the full desired state, not "what changed this time".
- So the lock only needs mutual exclusion, not enqueue order. As long as the last push to run reads the latest replica, ShipBob ends up with the latest state.
- Running a push more than once is safe: updates send the full state, so resending has no side effects; on create, if the SKU already exists, <code>FulfillmentProductService.createVendorProduct</code> looks up the existing product by SKU and backfills the record.
- Retries, the reconciler, and extra jobs all rely on this property.

#### Correctness preconditions

1. <b>Jobs only run after the replica write commits.</b> Guaranteed by job tickets. If the consumer crashes after the write, the event is either not acked and gets redelivered, or goes to the SQS retry queue. When it's consumed again, it's written again (equal versions are rewritten too) and the job is published again.
2. <b>Jobs eventually run.</b> SQS retries up to 10 times, then the job goes to the DLQ; once the reconciler is live, it catches whatever is left. On a 429, we defer and re-enqueue without counting it as an attempt, reusing the existing <code>RateLimitedRetryScheduler.deferRetry</code>.
3. <b>The lock can't expire mid-push.</b> <span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/e6d5ff00-0eaf-43e9-a1e5-1ce051e72526/40f2efb5-c25a-8154-b298-001c8b873fd5">The lock TTL is 10 seconds today. Two options: either set the TTL longer than the longest possible push (including the ShipBob timeout), or record in the sync state which replica versions the push was based on, and when writing the hash, give up and re-enqueue if a newer version has already been pushed.</span>

<span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/1b6bf5c8-4b41-4f88-ab96-56eed9c9c0c0/40f2efb5-c25a-8114-9de0-001cdad99b29">The whole flow is two short transactions, and the ShipBob call is never inside a transaction:</span>

```mermaid
flowchart TD
    event["catalogs event"] --> txn1["Txn 1: write if version is not lower than replica, publish push job"]
    txn1 -->|"job only runs after commit"| lock["Acquire product lock"]
    lock -->|"not acquired"| later["Retry in 2 seconds"]
    lock --> read["Read replica and settings, build desired state, compute hash"]
    read --> compare{"Hash equals lastSyncedHash?"}
    compare -->|"equal"| release["Release lock, done"]
    compare -->|"different or null"| call["Call ShipBob, outside any transaction"]
    callShipbob -->|"success"| txn2["Txn 2: write product to ShipBob ID mapping and lastSyncedHash"]
    callShipbob -->|"429"| defer["Defer and re-enqueue, not counted as an attempt"]
    callShipbob -->|"other failure"| fail["Short txn: record failure count and reason, throw so SQS retries"]
    txn2 --> release
```

If the ShipBob call succeeds but Txn 2 fails or the process crashes, the hash isn't written and the next trigger pushes again. Since pushes are safe to repeat, that's fine.

### Reconciler

We record push results in the sync state, periodically scan for the ones that didn't succeed, and re-enqueue them.

- On a schedule, compute the current hash for products of FBF brands, find the ones that differ from <code>lastSyncedHash</code>, and enqueue push jobs for them. This only reads the local DB; it doesn't call ShipBob or catalogs.
- It covers inconsistencies that no future event would trigger: products whose push failed and ran out of retries, setting flips, changes to the request-building code, and lost push triggers.
- <b>Each brand has a per-round cap</b>, e.g. only the first N products per round, with the rest left for the next round. Once the reconciler is live, bulk pushes no longer need a manual trigger, so this cap is a must.
- Products that exceed the failure limit are marked as <i>parked</i>, excluded from the reconciler, and alerted on, e.g. options that still have inventory and can't be deactivated (<code>VariantHasInventory</code>), or <code>DuplicateVariantNames</code>. Only 4xx-style business errors count toward the limit; 5xx and timeouts don't, otherwise a single ShipBob outage would park a large number of products.
- Roll it out in shadow mode first: only log how many products each round would push, without pushing. Turn it on after looking at the data for a while.

<toggle heading="h3">
Typical cases

Each case is described as trigger, replica, desired state, push.

<b>Product field changes</b>

- Fields ShipBob cares about, e.g. option name or barcode: the event writes the replica, the desired state changes, the hash differs, and we push an update.
- Fields ShipBob doesn't care about, e.g. images or retail price: the event writes the replica, the desired state doesn't change, the hash matches, and we don't push.
- Several changes in a row: every replica write publishes a push job. Jobs that run before the last write read an intermediate state and push once; the first job after the last write pushes the final state; the rest see a matching hash and skip.

<b>New product or option</b>

- New product: there's no product to ShipBob ID mapping, so we create the product on ShipBob, then write the mapping and the hash on success.
- New option on an existing product: the desired state has one more option, and the push creates a variant for it. Today the push job used by onboarding and reconnecting skips products that were already pushed altogether (the <code>FD-307169</code> TODO in the code); judging everything by hash fixes this as well.
- If the option has testers, we also create the tester product. Today a conflict when creating the tester product (<code>ProductAlreadyExists</code>) only logs a warning (<code>ShipbobProductClient</code>). In the new design it has to be treated as a failed push and the hash must not be written; otherwise the tester product stays missing and the reconciler can't detect it.

<b>Deleting an option</b>

- The option event writes the lifecycle state into the replica, and the option is no longer in the desired state.
- <span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/3444b08a-7521-4ac7-8324-0f024f3494b6/40f2efb5-c25a-8147-900f-001c119771fd">At push time, we compare the options in the desired state against those in </span><span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/3444b08a-7521-4ac7-8324-0f024f3494b6/40f2efb5-c25a-8147-900f-001c119771fd"><code>DbFulfillmentProductVendorMatches</code></span><span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/3444b08a-7521-4ac7-8324-0f024f3494b6/40f2efb5-c25a-8147-900f-001c119771fd">, and deactivate the extra ones on ShipBob.</span>
- If ShipBob refuses to deactivate because there's still inventory (<code>VariantHasInventory</code>), we don't write the hash. The reconciler retries in later rounds, and the product gets parked once it exceeds the failure limit.
- Deleting a whole product isn't covered here: product events don't check the lifecycle state today, and what to do on ShipBob needs a product decision; see open questions.

<b>FBF status transitions</b>

- <b>First-time onboarding:</b> import the brand first, then push all of its products once the import is done, throttled per brand. All of these products have a null <code>lastSyncedHash</code>, which every path treats as different. This replaces today's <code>FulfillmentEnqueuePushProductsJob</code>.
- <b>Reconnecting after a disconnect or expired credentials:</b> clear the brand's <code>lastSyncedHash</code> and do a full push, since data on ShipBob may have been changed while disconnected. The cleared hash is treated as different, same as null. If <code>vendorChannelId</code> changed, the brand switched ShipBob accounts, so we also clear the product to ShipBob ID mappings.
- <b>Admin turns </b><b><code>PRODUCT_SYNC</code></b><b> back on:</b> products changed while it was off will have a different hash. Before the reconciler is live, we trigger a resync when the setting is turned on; after that, the reconciler picks them up.
- <b>Brand becomes non-FBF:</b> consumers keep writing the replica, push jobs skip, and the reconciler excludes the brand. 401s from invalid credentials are skipped right away instead of going through SQS's default 10 retries.
</toggle>

### Rollout

1. <b>Start with "token-only jobs + recording the hash", still reading from </b><b><code>listProducts</code></b><b> at this stage.</b>
   <ul>
   <li>
   Benefits: 

   - easier to locate the error root cause;
   - reduce the extra shipbob calls at the early stage
   - easy rollback
   </li>
   <li>
   "Recording the hash" means creating the sync state table and shipping the whole flow: compute the hash of the desired state before pushing, compare it with <code>lastSyncedHash</code>, skip if equal, and write it after a successful push. Steps 2 and 3 keep using this table and this logic; only the data source changes.
   </li>
   <li>
   All push paths (event-triggered, brand onboarding, resync) switch over together, and we record a baseline.
   </li>
   <li>
   This step alone fixes three problems: stale data overwriting newer data, inconsistent option name sources, and pushing changes ShipBob doesn't care about. The cost is a temporary increase in catalogs calls, since every job now fetches the full product and all barcodes; the hash only cuts ShipBob calls.
   </li>
   <li>
   Option names: in this step all paths take the option name from <code>listProducts</code>. If we end up deciding the replica uses <code>event.name</code>, this step should use the <code>name</code> returned by <code>listProducts</code>, so option names on ShipBob only change once; if we decide on <code>displayName</code>, this step uses <code>displayName</code> everywhere. So ideally we settle the option name decision before step 1 ships.
   </li>
   <li>
   <b>Compatibility:</b> the job payload changes, and there will still be old-format jobs in the queue (messages are retained for up to 14 days, and some may sit in the DLQ). We ship in two deploys: first, the handler ignores the snapshot fields, and the three consumers and resync stop populating them, while the fields themselves stay with defaults; once there are no old jobs left in the queue or the DLQ, the second deploy removes the fields.
   </li>
   <li>
   <b>Rollback:</b> add a per-brand setting that skips the hash comparison and always pushes. If the hash logic has a bug that judges a real change as "equal", we'd silently miss pushes; this setting stops the bleeding immediately, and a resync backfills what was missed. Since the handler accepts both job formats, all of step 1 can also be reverted by rolling back the deploy.
   </li>
   <li>
   The main reason to do this step first is to set up a way to validate step 2. Once step 1 is live, the "build the desired state from <code>listProducts</code>" path becomes the reference for step 2. If we ship both steps together and see a difference on ShipBob, we can't tell whether it's the hash logic or the replica data.
   </li>
   </ul>
2. <b>Then build the replica, validate it side by side, and cut over.</b>
   1. Create the replica tables and start writing from the consumers, with nothing reading from the replica yet.
   2. Initial import: run shipping's import job for every brand with ShipBob credentials; see the conventions in the replica section.
   3. Shadow comparison in the push job: keep pushing from <code>listProducts</code> data, but also build the desired state and hash from the replica, compare the two, and only log the result without changing push behavior. Differences are counted in three buckets by cause:
      - <i>Replica behind:</i> the replica's version is lower than what <code>listProducts</code> returned, meaning the event hasn't been consumed yet. This resolves on its own. Both sides use the same <code>version</code>, so they can be compared directly.
      - <i>Same version, different desired state:</i> this is the real problem, e.g. a field missing from the event or a mapping bug in the consumer. We also log the field-level diff to help pinpoint it.
      - <i>Different option name rule:</i> if the replica switches to <code>event.name</code>, this bucket is expected. We compare and count option names separately so they don't drown out other differences.
   4. Bulk comparison: the push job only covers recently changed products, so we also run a backfill that pages through <code>listProducts</code> per brand and compares each product against the replica, covering all FBF products.
   5. Once "same version, different desired state" is close to zero, use a per-brand setting to switch the push's data source to the replica, starting with a few brands and then expanding. The meaning of the hash doesn't change, so flipping the setting back is a rollback, and switching in either direction doesn't need a new baseline.
   6. The three scheduled jobs are validated and switched over in the same order.
3. <b>Finally, ship the reconciler.</b>

<toggle>
Source comment

If there are still differences after the cutover, the impact depends on which side is wrong: if the replica is right and the hash recorded in step 1 came from stale data, we just push one extra time and ShipBob ends up correct; if the replica is wrong, we push wrong data to ShipBob. That's why the step 2 validation has to be done before the cutover.
</toggle>

Recording a baseline effectively assumes "the data on ShipBob is already correct", so we handle brands differently:

- <b>Brands with the barcode setting off:</b> only write the hash, don't push. Once the setting is turned on, the desired state changes, and the push happens via resync (before the reconciler) or the reconciler (after).
- <b>Brands with the barcode setting already on:</b> leave the hash null. A null hash is treated as different, so resync or the reconciler pushes once. It's hard to tell whether a resync on the old path actually succeeded, so we don't assume it did.

If step 2 switches the option name to <code>event.name</code>, the desired state changes and the rename gets pushed. That's expected; we shouldn't reset the baseline for it.
</toggle>

<toggle heading="h2">
Alternatives considered

<b>Poll catalogs on a schedule to sync the replica</b>

- Why not: latency depends on the polling interval, and it puts constant load on catalogs, which goes against the goal of reducing catalogs reads.

<b>Compute the hash over a list of fields</b>

- How: specify "which replica fields go into the hash" and hash those.
- Why not: we'd end up with two definitions of "what ShipBob receives": the request-building logic and the field list. When they disagree, nothing errors out. For example, when the default packaging setting is turned on, the request changes but none of the listed fields do, so the change is silently missed.
</toggle>

<toggle heading="h2">
Risks Analysis

### Data correctness

- <b>Events missing fields the request needs.</b> Events don't have <code>displayName</code>. Product description, <code>unitMultiplier</code>, <code>madeInCountry</code>, SKU, <code>hasTesters</code>, GTIN, both tariff codes, price, lifecycle state, and barcode are all in the events. We still need to confirm whether the product name returned by <code>listProducts</code> is translated, and <span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/db879d3c-5394-4031-aefc-1321ee57c7c1/40f2efb5-c25a-815e-9135-001c63207600">check where other fields like the customs description come from.</span>
- <b>Bulk option renames.</b> Once we standardize on <code>event.name</code>, non-English and very long option names get renamed once on ShipBob, which could trigger <code>DuplicateVariantNames</code>. We should first count the affected options in Snowflake.
- <b>The baseline locks in inconsistencies that already exist before launch.</b> This includes data overwritten by stale snapshots, option names from inconsistent sources, and jobs sitting unhandled in the DLQ.
- <b>The replica silently diverging from catalogs</b>, e.g. due to a consumer bug. We can sample at a low rate and compare the versions returned by <code>listProducts</code> against the replica; when we find a problem, rerun shipping's import job for the affected brands.
- <b>Changing the request-building code changes every brand's hash.</b> We rely on the reconciler's per-brand cap, or bump the hash version and reset the baseline.
- <b>Lock expiry.</b> If a push runs longer than the lock TTL, an older push can overwrite a newer one; see correctness precondition 3.
- <b>Multi-database routing.</b> The replica tables and the sync state table need to be sharded the same way as the existing FBF tables.

### When a dependency goes down

<b>catalogs down</b>

- How catalogs publishes events: inside the catalogs transaction, a post-write listener (<code>PublishableEntityChangeEventListener</code>) sends an <code>EntityChangedEventJob</code> to SQS before commit; if the SQS send fails, the catalogs transaction rolls back. When the job runs (<code>EntityChangedEventJobHandler</code>), it re-reads the entity from the DB: if the version is lower than the job's, it retries later; otherwise it publishes to Kafka. So every change catalogs commits is guaranteed to produce an event.
- catalogs DB down: the write itself fails, so there's no change and no event.
- catalogs fails to publish to Kafka: the job retries up to 10 times, then goes to the DLQ (retained for 14 days, queue priority <code>CRITICAL</code>), where it can be replayed.
- During this time the replica stays at its pre-outage state. Push jobs and the three scheduled jobs keep reading from the replica as usual; the parts of the scheduled jobs that write back to catalogs fail; brands onboarding for the first time can't be imported, since the import calls <code>listProducts</code>.

<b>ShipBob down</b>

- Pushes fail, the hash isn't written, and jobs go through SQS retries and then the DLQ. Once ShipBob recovers, the reconciler re-pushes them, subject to the per-brand cap.
- While ShipBob is timing out, pushes hold the lock for a long time and are more likely to exceed the TTL, so the lock TTL should be set based on the ShipBob call timeout.
- 5xx and timeouts don't count toward the parked failure limit; see the reconciler section.

<b>shipping down</b>

- Consumers stop consuming, events stay in Kafka, and on recovery they resume from the last committed offset, with versions handling ordering. Push jobs in SQS aren't lost.
- If shipping crashes halfway through a push (e.g. the main product was updated but the tester product wasn't), the hash isn't written, so the next push sends the full state and fills in the gap.
- <b>If shipping is down longer than the Kafka topic retention, unconsumed events are lost.</b> The replica stays stale, and the reconciler can't detect it because the hash matches the stale state. In that case we need to rerun shipping's import job for all brands. Auto-created topics only retain 1 day by default (<code>KafkaEventStreamInitializer</code>); we need to check the infra repo for whether <code>products</code>, <code>product-options</code>, and <code>product-option-fulfillment-preferences</code> are overridden in terraform. As mitigation, alert on consumer lag for these three topics, with a threshold well below the retention.
</toggle>

<toggle heading="h2">
Open questions

- <span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/fe004d2d-1685-45da-ad81-c7a9f15e687e/40f2efb5-c25a-8174-aade-001c274dad26">Whether option and product names use the original text or the English translation.</span> Ideally decided before step 1 ships, so option names on ShipBob only change once. If we must keep <code>displayName</code>, either catalogs adds an English name field to the event (catalogs ships first, then re-publishes events to backfill existing data, and shipping ships last), or we go with the "events are just notifications" alternative.
- How to handle existing inconsistencies when recording the baseline: accept them, sample-read ShipBob and compare, or do a full push once.
- Whether to unlist products on ShipBob when a brand turns off FBF. Note that after a disconnect or expired credentials, we no longer have valid credentials to call ShipBob.
- What to do on ShipBob when catalogs deletes a whole product. Product events don't check the lifecycle state today. Deleting an option is already settled; see typical cases.
- Every reconciler round recomputes the desired state and hash for every FBF product. Since setting flips don't produce events, we can't precompute and store the current hash when writing the replica. We still need to estimate this cost and whether it needs to be computed in batches.
- How long to keep a brand's replica data after it's been disconnected for a long time.
- On reconnect, <code>createDefaultsForOnboardingInSession</code> resets <code>ORDER_SYNC</code> and <code>INVENTORY_SYNC</code> to off. This is existing behavior unrelated to this project, but we should confirm it's intended.
</toggle>

<toggle heading="h2">
Milestones

1. Token-only jobs + recording the hash: sync state table, switching all push paths, adding the lock, compatibility with the old job format, the rollback setting that skips the hash comparison, recording the baseline.
2. Replica: three replica tables, shipping's import job and the initial import, validation (shadow comparison in the push job and bulk comparison), switching the push and the three scheduled jobs to the replica brand by brand.
3. Daily reconciler: shadow mode, per-brand cap, parked state and alerting.

Separate project / stretch goal: general proactive rate limiting for ShipBob.
</toggle>

<toggle heading="h2">
Monitoring

- <span discussion-urls="discussion://40e2efb5-c25a-800d-af82-dba6e7e1d37e/93cba789-0fc6-42e7-843a-66f874b7cef9/40f2efb5-c25a-8186-aa13-001c1b05bc82">Impact: number of ShipBob pushes, number of 429s, volume of catalogs calls.</span>
- Before cutover: counts for each of the three difference buckets in the validation; "same version, different desired state" is what decides whether we can cut over.
- Health: number of products whose hash differs, number of parked products, latency from event publish to replica write, number of pushes that ran longer than the lock TTL.
- Alerts: consumer lag on the three catalogs event topics, with a threshold well below the topics' retention.
</toggle>
</content>
</page>