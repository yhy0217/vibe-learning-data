# Product Replication to Shipping Eng Design Doc — All Comments & Discussions (41)

- **Page**: https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c
- **Exported**: 2026-12-22T20:29:04.973Z
- **Total discussions**: 41 (open: 38, resolved: 3)

---

## 1. [Open] `eyed per p...e request.`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-805c-9ead-d6648469265a/4232efb5-c25a-8078-9670-001c4e18f5e0`

**chinmaya.nathany@faire.com** (2026-11-25T19:49:57.796Z):

Is this true for updates too, eg: if 1 option updates, do we update the entire product?

**rohit.bansal@faire.com** (2026-11-25T20:20:17.393Z):

Today I think the productOptionEventConsumer patches only the changed option, I think this will send all active options on the product. Worth noting that a 4xx on one bad option (like a duplicate option name) would block updates to other options on the product.

**hanyu.yao@faire.com** (2026-11-27T18:52:27.692Z):

yes that's true for updates too, and it's a tradeoff to start lean

Given this only affects products hitting a 4xx and when it happens it'll park + alert, it should be a low-probability case. I think we can keep track of how often active-option 4xxs (like <code>DuplicateVariantNames</code>) actually block sibling updates during shadow mode / rollout, and if that turns out to be frequent later, we can 
  1. either: add a column for option-level hashing 
  2. or: move to option-level tracking (table size will explode, then)

Or do we already have a sense of how frequently this happens today? <mention url="user://2f64e056-e3ea-42cd-9190-71cf477c12f5/chinmaya.nathany@faire.com">Chinmaya Nathany</mention> <mention url="user://28cd872b-594c-81b3-be6e-000287f8dd51/rohit.bansal@faire.com">Rohit Bansal</mention>

**rohit.bansal@faire.com** (2026-11-30T19:52:52.248Z):

I don’t think it happens that often, aligned on keeping it lean for now

---

## 2. [Open] `Only the f...uled jobs.`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8068-a552-e090ecb6dc9d/41d2efb5-c25a-800a-b0be-001c28e5db75`

**ben.klassen@faire.com** (2026-11-19T15:15:03.502Z):

P1: For the shape of replication, should this be modelled as an explicit ‘push’ action from catalogs when these fields are updated, rather than passively replicating all the time? This could be an incremental improvement in the future rather than necessary right now, but could be implemented fairly simply using purpose-built hibernate hooks for now rather than the generic replication logic.

I bring it up because one of the biggest write loads on the monolith database right now is product replication (30%). Load will start low with fewer FBF brands, but the monolith shows that DB load could quickly explode

**ben.klassen@faire.com** (2026-11-19T15:17:59.494Z):

Shipping then also doesn’t need to subscribe to the general product event streams at all

**hanyu.yao@faire.com** (2026-11-19T18:17:03.960Z):

• the monolith's 30% product replication load can actually be another strong point in favor of Data Scope Option 1 (FBF brands only) over replicating all brands.
      ◦ currently, load estimation with FBF-only (240 brands): 
          ‣ the exp CRDB write load = \~20K writes/day (\~0.2 writes/s, \<1% of shipping's current CRDB load)

  • also we’ve already had logics where <code>shipping-worker</code> consumes and filters these 3 event streams in memory today, so in my understanding putting a custom Hibernate push hook in <code>catalogs</code> would couple <code>catalogs</code>' write path to shipping; ex.
  • catalogs need to select which brands are FBF and do brand/field selection for shipping to consume
  • (may also have to) duplicate the <code>sourceVersion</code> ordering, retry, and backfill handling we get out of the box from the event bus + <code>BatchReplicatedEntityEventConsumer</code>

so I feel starting with standard <code>BatchReplicatedEntityEventConsumer</code> under FBF-only feels like the right tradeoff for now

and we can treat an explicit catalogs-side push as a future optimization if FBF scale grows significantly

---

## 3. [Open] `FBF`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80e3-887b-ca11ec9b14f4/4222efb5-c25a-80b0-af2a-001c6b00b90d`

**chinmaya.nathany@faire.com** (2026-11-24T18:34:06.288Z):

Are there any other codebase examples of selective replication? Is there a format we can follow? 

I agree that replicating the entire catalog feels very redundant

**ben.klassen@faire.com** (2026-11-25T20:16:11.683Z):

I’d strongly push for only FBF rather than all brands, to keep the separation of concerns alongside the material impact of the load on our DB. Product replication will dwarf most other database load in the service if we replicate all

We do selective replication in some other instances, but that was part of why my gut feeling is that this would be better as an explicit ‘sync’ push from the catalogs service to differentiate from passive replication

If you don’t need localized data, I’d also recommend copying the layouts model where they [check for material changes](https://github.com/Faire/backend/blob/ce3b849301b82300878a20016fca13e10a304f0f/layout/src/main/kotlin/com/faire/layout/persistence/DbProduct.kt#L450) before writing if you use a standard replication listener with shipping-side filtering

**hanyu.yao@faire.com** (2026-11-27T17:17:31.443Z):

Agreed on FBF-only, we can combine both patterns in our consumers:

1. Brand-level selective filtering (<code>shouldConsume</code>): <mention url="user://2f64e056-e3ea-42cd-9190-71cf477c12f5/chinmaya.nathany@faire.com">Chinmaya Nathany</mention> yes we can follow <code>shop-integration</code>'s <code>ProductEventConsumer</code> / <code>FaireBrandProductOptionEventConsumer</code> precedent

<mention url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c#4222efb5c25a804e96fdcab5a7a26863">Existing work for reference: shop-integration  only copies brands that have had Shopify integration (selective copy)</mention> 

2. Field-level material-change check (<code>hasRelevantChanges</code>): thanks <mention url="user://def5e447-9c5d-40da-842f-4949ff07970e/ben.klassen@faire.com">Ben Klassen</mention>  - we don't need localized data, so we can copy <code>layout</code>'s <code>createOrUpdateExistingIfRelevant</code> + <code>hasRelevantChanges(event)</code> pattern to skip CRDB writes when only non-ShipBob fields change. added to doc already.

<mention url="https://app.notion.com/p/4252efb5c25a806386ebd139193a1917" />

---

## 4. [Open] `Per-brand ...complete).`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/4222efb5-c25a-8012-ba72-f20e87c9ebf3/4222efb5-c25a-806b-ac78-001c4628ef3c`

**chinmaya.nathany@faire.com** (2026-11-24T18:23:20.879Z):

Thought: Is there a way to reuse the PublishableEntityBackfill logic filtered to a brand here?

**chinmaya.nathany@faire.com** (2026-11-24T18:29:24.798Z):

Also: How does the current initial product sync to ShipBob work? Can we use the same trigger?

**hanyu.yao@faire.com** (2026-11-27T17:39:13.797Z):

1. I don't think we can reuse <code>PublishableEntityBackfill</code> filtered to a brand it's an operator-triggered Backfila job rather than a runtime flow <code>shipping</code> can invoke automatically on brand onboarding, and since it sends events async across 3 separate entity backfills with no completion signal, <code>shipping</code> wouldn't know when all 3 tables finished importing to mark import complete and safely start pushing to ShipBob (whereas <code>InternalFetchEntityEventPayload</code> in 3.3.1 gives us a clear completion boundary)

2. Yes we reuse the exact same trigger

today <code>ShipbobOnboardingService.handleOauthCallback</code> publishes <code>FulfillmentEnqueuePushProductsJob</code> (which pages <code>listProducts</code> and fans out <code>FulfillmentPushProductsJob</code>s); in the new flow we just swap it to enqueue the per-brand import job, and once done, trigger <code>SyncBrandProductsJob</code> (4.2 Option 1).

---

## 5. [Open] `4. Hop 2: ...to ShipBob`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80be-8448-ddf0d36f8d52/4212efb5-c25a-80bc-aec1-001c034777d4`

**chinmaya.nathany@faire.com** (2026-11-23T21:51:12.312Z):

Same here, this section is hard to understand - can we make it more concise and the language simpler?

I find that I need to go through quite a few iterations with AI to make these sections more readable + glanceable 🙌

**chinmaya.nathany@faire.com** (2026-11-23T21:52:03.243Z):

Overall, I think we can start lean here and build incrementally as we go - so my prior is that starting with timestamps and then building on it is fine

**hanyu.yao@faire.com** (2026-11-24T16:40:31.409Z):

Totally agree on starting lean! Just wanted to double-check hash vs. timestamps solutions:

• with the AI summaries cache excluded (see updated <mention url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c#41b2efb5c25a804f95dad13fbd264b36">Required engineering work:</mention> ), (in my understanding) the only extra work that hashing over timestamps is adding two columns on the sync table + hashing the <code>FulfillmentProduct</code> we're already building, so it's pretty lean to start with too

• also timestamps have the drawbacks discussed here (<mention url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c#41b2efb5c25a80c29841dfb5adf7d648">Non-event changes need manual bumps: Flipping brand settings or changing request-builder logic requires explicitly bumping last_updated_at (easy to miss when toggling settings in Admin).</mention> )

wondering given that if we still want to start with timestamps, or does starting with hash make more sense now? 

also looping in <mention url="user://3a4d872b-594c-8105-b2ad-00026d562e61/ben.cassell@faire.com">Benjamin Cassell</mention> so we can quickly align : )

---

## 6. [Open] `last_updated_at`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/7a12efb5-c25a-830a-b25b-817bb0993ecf/4232efb5-c25a-80b8-86e2-001c19eab157`

**ben.cassell@faire.com** (2026-11-25T20:02:54.303Z):

I mentioned this elsewhere, but this is just the <code>updated_at</code> column in Hibernate that comes from <code>DbTimestampedEntity</code>. There isn’t a need to roll this functionality ourselves, it’s an existing pattern that you should be able to use.

**rohit.bansal@faire.com** (2026-11-25T20:29:49.164Z):

If we use the existing updated\_at column, then won’t this be updated when the push job (Txn 2) writes <code>synced_up_to_at</code> / <code>last_synced_hash</code> / <code>last_attempt_at</code> ? 
If this gets auto bumped, then the <code>updated_at</code> becomes newer than the <code>synced_up_to_at</code> which triggers an update on the next push job each time?
Or am I misunderstanding the suggestion

**ben.cassell@faire.com** (2026-11-26T13:54:12.240Z):

That’s actually a really good point I hadn’t considered. It WILL get updated, the <code>updated_at</code> Hibernate semantics are that the column updates whenever you do anything write-ish in a transaction, but it’s definitely likely that <code>synced_up_to_at</code> could always end up less than <code>updated_at</code> as a result (because you store the synced at and then updated\_at bounces ahead of it immediately). This is solvable, I’m sure, but <mention url="user://3c7d872b-594c-8122-8152-000282f3ad84/hanyu.yao@faire.com">Hanyu Yao</mention> be aware of this edge case. I don’t think we want to be in the business of writing our own <code>updated_at</code> type logic, I think we’d rather use the regular <code>DbTimestampedEntity</code> integration and then fix how <code>synced_up_to_at</code> is set in order to not cause problems. What the specific solution looks like for doing that, I’m not sure, but there must be some approach that works.

---

## 7. [Open] `Pros:`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8041-97c7-c8c3007a32f2/4222efb5-c25a-80e1-84b2-001c93037698`

**chinmaya.nathany@faire.com** (2026-11-24T18:27:06.087Z):

There is another pro here, targeted retries are easier. Eg: A goose query to modify last\_updated\_at to force a resync. It is harder to do this with a hash though not impossible

**ben.cassell@faire.com** (2026-11-24T20:08:27.224Z):

We still get this with the hash! The 15 minute PENDING job still picks things up based on timestamp alone. Hash is just used to exclude already-sent items, not to determine what the job looks at for candidacy.

**ben.cassell@faire.com** (2026-11-24T20:29:19.869Z):

(FYI if you want to have some kind of job that force-repushes unchanged values that could just be done with a setting, e.g. “FORCE\_SHIPBOB\_RESYNC” that causes hash-bypass…turn it on, query + update the timestamps, anything touched will force-send, then turn the setting back off)

---

## 8. [Open] `Non-event ...in Admin).`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80c2-9841-dfb5adf7d648/41c2efb5-c25a-802a-97f5-001c1d40bf55`

**ben.cassell@faire.com** (2026-11-18T20:45:02.754Z):

In my mind the hash approach is cleaner and more idiomatic. I feel like this approach is brittle and has drawbacks that are addressed by hashing and it’s really just a “better” version / alternative.

**chinmaya.nathany@faire.com** (2026-11-24T18:28:43.388Z):

<mention url="user://3a4d872b-594c-8105-b2ad-00026d562e61/ben.cassell@faire.com">Benjamin Cassell</mention> <mention url="user://3c7d872b-594c-8122-8152-000282f3ad84/hanyu.yao@faire.com">Hanyu Yao</mention> How does the hash approach work around this? What is the hash composed of?

**ben.cassell@faire.com** (2026-11-24T20:05:50.895Z):

The vision is that we're hashing the ShipBob request we intend to send, ignoring fields that aren’t important to the “update”.

The <code>updated_at</code> > <code>lastSynced</code> timestamps still exist in the outlined approach, but not as definitive “to send” markers.

Hashes solve a couple of problems regardless of any other details of the approach, the big two I can think of are false positive field changes (i.e. <code>updated_at</code> is bumped but the field is irrelevant to SB) and also A→B→A on fields we DO care about (i.e. an important field changes then changes back prior to send). The hash short-circuits any of these sends during the 15 minute PENDING job, and then also would inform of non-DB resident changes to actually send during the daily sweep.

---

## 9. [Open] (page-level)
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8048-8abd-e1cd324b012c/1082efb5-c25a-82f3-a5b3-0383cce60401`

**chinmaya.nathany@faire.com** (2026-11-23T18:52:34.749Z):

<mention url="user://3c7d872b-594c-8122-8152-000282f3ad84/hanyu.yao@faire.com">Hanyu Yao</mention> Can we move this to the Eng Design Docs repo on Notion?

**hanyu.yao@faire.com** (2026-11-23T19:04:24.440Z):

<mention url="user://2f64e056-e3ea-42cd-9190-71cf477c12f5/chinmaya.nathany@faire.com">Chinmaya Nathany</mention> it’s here <mention url="https://app.notion.com/p/4212efb5c25a804a95bcc6a505012d70" /> (created a link to this page to preserve the original comments)

---

## 10. [Open] `Fulfillment preferences`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-806c-bb59-e07552516ff8/41d2efb5-c25a-800f-87d1-001ce8957129`

**ben.klassen@faire.com** (2026-11-19T15:16:19.752Z):

P3: Should this just be in the shipping service already?

**hanyu.yao@faire.com** (2026-11-19T18:27:17.079Z):

(let agent) checked the history, per the [Fulfillment Barcodes doc](https://app.notion.com/p/3352efb5c25a8083a6cad476c8bfbbd9) and PR [#251234](https://github.com/faire/backend/pull/251234), it was intentionally placed in <code>catalogs</code> because brands edit these fields alongside product options (single/bulk product editors, XLSX bulk upload, Maker API v2), and non-FBF brands also use wholesale-unit barcodes for other 3PLs (1,005 brands have rows vs. 240 FBF brands)

later PRs ([#270302](https://github.com/faire/backend/pull/270302) / [#270303](https://github.com/faire/backend/pull/270303)) also added <code>fulfilled_by_faire_out_of_stock_behavior</code> to the same table, which <code>carts</code>, <code>search</code>, <code>layout</code>, and <code>backend-orders</code> (<code>ProductOptionQuantityOrderValidator</code>) all replicate and read today.

so I think moving ownership out of <code>catalogs</code> would be a larger cross-service migration, which feels out of scope for this project

---

## 11. [Open] `Required e...if chosen:`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8083-bf1f-f0252ec04038/4222efb5-c25a-8097-9a3c-001cc7b85a68`

**chinmaya.nathany@faire.com** (2026-11-24T18:29:38.977Z):

What’s the approximate t-shirt size of this work?

**hanyu.yao@faire.com** (2026-11-27T17:20:27.042Z):

roughly Small-Medium (\~1–1.5 eng-weeks) - breakdown:

• <code>catalogs</code> RPC extension (<code>M1.1</code>): S (\~1–2d) 
• Consumer brand filter (<code>shouldConsume</code> + cache): S (\~1–2d)
• Per-brand onboarding hook & initial import job (<code>M1.4</code>): M (\~3–5d)

---

## 12. [Open] `Initial lo...~21 hours.`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-809a-b4a3-d79dc51120a7/4212efb5-c25a-808b-ab5d-001c861a6d46`

**chinmaya.nathany@faire.com** (2026-11-23T20:31:49.924Z):

I'm not too concerned about a one time backfill

**hanyu.yao@faire.com** (2026-11-23T21:29:07.547Z):

I agree; would you prefer option 2 more than option 1 though? 
I think there was a discussion related to the concerns abt write load here <mention url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c#41b2efb5c25a8068a552e090ecb6dc9d">Only the fields shipping uses today to build ShipBob requests (ShipbobProductRequestFactory, FulfillmentProductService) and to run the three scheduled jobs.</mention>

---

## 13. [Open] `The push b...main layer`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8083-a873-fc56c135c73b/41d2efb5-c25a-8021-a7c0-001c6fd2e024`

**ben.klassen@faire.com** (2026-11-19T15:27:45.700Z):

This seems to contradict the prior paragraph? Are the fulfillment product and item in new tables?

If it’s a fulfillment domain layer, then the shipping service should own the table but you way it’s a replicated copy of a table owned by the catalogs service?

If this was an isolated domain layer, I would expect the shipping service to have a <code>fulfillment_product</code> entity or similar that stores an identifier key linking it to a replicated <code>product</code>

**hanyu.yao@faire.com** (2026-11-19T18:54:55.252Z):

ohh the wording here might be confusing, the<code>FulfillmentProduct</code> and <code>FulfillmentItem</code> here are in-memory Kotlin domain models only but not new DB tables 

On the persistence side, the replicated <code>products</code> / <code>product_options</code> / <code>product_option_fulfillment_preferences</code> tables stay pure read-only copies of <code>catalogs</code>, and shipping-owned fulfillment metadata lives in separate <code>shipping</code>-owned <code>fulfillment_*</code> tables joined by token (existing <code>fulfillment_product_vendor_matches</code> + the new sync-state table in 4.1)

---

## 14. [Open] `Option 2`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8077-81b2-cbc29803976d/41d2efb5-c25a-808f-b523-001c2d63553c`

**ben.klassen@faire.com** (2026-11-19T15:30:21.829Z):

Is there an option 3 here where you have products replicated (model based on the above decisions), then you have <code>fulfillment_</code> tables that join to those (for the backing data) and allow you to record fulfillment-specific data such as when you last synced it to the vendor etc?

**hanyu.yao@faire.com** (2026-11-19T19:08:36.306Z):

Yes and that's actually the proposed design!
• replicated backing data (3.1.1): pure replicated tables (<code>products</code>, <code>product_options</code>, <code>product_option_fulfillment_preferences</code>) owned by <code>catalogs
</code>
• shipping-owned <code>fulfillment_*</code> tables joined by token: existing <code>fulfillment_product_vendor_matches</code>  + the new sync-state table in 4.1

---

## 15. [Open] `A separate...1.2 below.`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4232efb5-c25a-8089-bac3-001c0b34623e`

**chinmaya.nathany@faire.com** (2026-11-25T19:52:24.472Z):

<mention url="user://28cd872b-594c-81b3-be6e-000287f8dd51/rohit.bansal@faire.com">Rohit Bansal</mention> Are you aligned with this part?

**rohit.bansal@faire.com** (2026-11-25T20:17:58.815Z):

Yes aligned on keeping this in a separate CRDB table, seems safer than overloading the vendor matches table and handling non null vendor product ids. Also keeps this separate from prepacks given we are making changes right now.

---

## 16. [Open] `Vendor-mat...failures).`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8098-9702-ffa3ddae9611/4212efb5-c25a-8048-ae8d-001c8e6c44ee`

**chinmaya.nathany@faire.com** (2026-11-23T21:49:50.118Z):

Can this be relaxed or would it be a lot of work?

**hanyu.yao@faire.com** (2026-11-24T15:54:16.007Z):

added discussion abt relaxing:

<mention url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c#4222efb5c25a8019b9bcd4e8ee6d8031">Consideration about relaxing vendorProductId to nullable - more invasive and risky: FulfillmentProductVendorMatchesQueries and existing callers (existsByProductToken, findVendorProductIdByTokenAndVendor, inventory/shipment/fulfillment-request paths, etc.) assume that a row's existence implies the product is already created in ShipBob with a non-null vendorProductId, so every query and caller would need vendorProductId IS NOT NULL guards.</mention> 

also added one more reason for separating the table according to Rohit’s comment above:
<mention url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c#4222efb5c25a81f0a586f1e8383f99b6">ShipBob Prepacks is also adding rows to fulfillment_product_vendor_matches with product_option_token = NULL and a non-null prepack_recipe, so keeping sync state in a dedicated fulfillment_product_vendor_sync_states table is simpler and safer than overloading and retrofitting the existing table.</mention>

---

## 17. [Open] `failure_count`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80d1-a18c-c8e6a464ad3c/4232efb5-c25a-80c1-bd15-001cb618ee56`

**chinmaya.nathany@faire.com** (2026-11-25T19:53:14.797Z):

Can these failure and attempt states be added later, can we keep these lean for now?

Overall, I think the columns below this can be simplified a bit

**hanyu.yao@faire.com** (2026-11-27T18:56:15.990Z):

simplified version: <mention url="https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c#41b2efb5c25a80208600f4ca91e7083d">Proposed table structures, if chosen</mention> 

This version is kept but collapsed to preserve existing comments for further discussion

---

## 18. [Open] `last_updated_at`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8008-9c2a-da522be7a1de/4222efb5-c25a-8087-9af1-001c973d1afd`

**ben.cassell@faire.com** (2026-11-24T20:06:41.777Z):

This can really just be the default time-stamp <code>updated_at</code> approach provided by our codebase / Hibernate I think. Updates on this are automatic, as long as the DB type is annotated properly it should get changed no matter what on any entity changes.

**ben.cassell@faire.com** (2026-11-24T20:07:32.344Z):

(This eliminates the class of problems below WRT “remembering” to bump the timestamp, it just happens naturally when the entity changes)

---

## 19. [Open] `0. Open en... decisions`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80bd-9ae7-f75f54246458/41c2efb5-c25a-80e7-8eaa-001c8e4f9175`

**ben.cassell@faire.com** (2026-11-18T20:40:10.540Z):

I think given the pros / cons listed, there’s ability here to mark some of the decisions as “default” or “recommended” and the other as alternatives, can we do that and then start an explicit discussion on Slack to come to alignment? (Right now offhand to me it looks like FBF Only and pure copy are likely correct, and the hash approach is almost certainly correct).

---

## 20. [Open] `(Potential...n question`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80fe-b198-c009ace1510c/4212efb5-c25a-8086-9a22-001c63bf7c6a`

**chinmaya.nathany@faire.com** (2026-11-23T20:31:19.088Z):

I think we can handle this in follow on work

---
## 21. [Open] `2.2.3 Data...comparison`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8034-9706-e409ec459332/4212efb5-c25a-80b7-a299-001cf9cbbe24`

**chinmaya.nathany@faire.com** (2026-11-23T21:40:57.928Z):
Can we make this section more readable? We don’t need the granular details but would be helpful to have these more glanceable

---

## 22. [Open] `3. Hop 1: ...to replica`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80c0-bdfb-e47d7c2b606c/4212efb5-c25a-80f7-bfb9-001c7ca54dd2`

**chinmaya.nathany@faire.com** (2026-11-23T21:48:58.882Z):
Can we make sections 3 & 4 more concise and more readable - there seems to be a lot of detail here, which on one hand is great but also results in the more critical parts becoming more buried

---

## 23. [Open] `3.1 Replic...t_* tables`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8027-a376-fe03682b1c86/41c2efb5-c25a-8025-9e6d-001c7c614afc`

**ben.cassell@faire.com** (2026-11-18T20:42:08.397Z):
Shop-integration is a precedent for option 1. `DbFaireBrandProduct` is a brand-scoped copy keyed by the Faire token, with a separate match table. Its "temporary" write-enforcer exception is still in place, which supports the con you list for option 2.

@ben.klassen had been asking about an explicit fulfillment layer, that can be `FulfillmentItem`.

Also not sure if it’s worth naming the tables to indicate that they are explicitly downstream copies or not.

---

## 24. [Open] `USA price ...Multiplier`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8016-b248-fd73cad1c217/4212efb5-c25a-80dd-beaa-001c071f053f`

**rohit.bansal@faire.com** (2026-11-23T22:02:37.135Z):
small note: I believe we multiply wholesale price by unit multiplier (except for testers) since Faire’s price is per each and in ShipBob for case pack products we need to multiply

---

## 25. [Open] `shipping r...ilestone 1`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80cf-8d88-d2d995c963f5/41d2efb5-c25a-806d-b179-001cdf4e00a3`

**ben.klassen@faire.com** (2026-11-19T15:32:25.661Z):
I like this - it feels like it ties nicely in as an ‘onboarding’ sync that extends well in the future

---

## 26. [Open] `fulfillmen...ync_states`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4232efb5-c25a-8011-8198-001cff4beecd`

**chinmaya.nathany@faire.com** (2026-11-25T19:47:59.263Z):
`fulfillment_product_vendor_sync_states`?

---

## 27. [Open] `fulfillmen...or_matches`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80cd-86ce-c15880499552/4212efb5-c25a-8000-8830-001cd2dc33ac`

**rohit.bansal@faire.com** (2026-11-23T22:25:30.061Z):
ShipBob Prepacks is adding rows to `fulfillment_product_vendor_matches` with `product_option_token = NULL` and a non-null `prepack_recipe`. Any new queries this project adds to that table (for soft-delete deactivation diffing or clearing matches on `vendorChannelId` reconnect) should filter `prepack_recipe IS NULL` so prepack rows are not accidentally deactivated or wiped

---

## 28. [Open] `synced_up_to_at`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-806b-8d77-c906e5c13161/4232efb5-c25a-80b1-9e79-001c22b68e33`

**chinmaya.nathany@faire.com** (2026-11-25T19:50:48.411Z):
sync_started_at?

---

## 29. [Open] `last_synced_at`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8031-9e39-eba30e382e34/4232efb5-c25a-80c5-a8fd-001cf22b0bcb`

**chinmaya.nathany@faire.com** (2026-11-25T19:51:15.666Z):
Can we just call this lastSyncStartedAt and consolidate the 2 syncedAt columns?

---

## 30. [Open] `excluding ...ce_version`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/7a12efb5-c25a-830a-b25b-817bb0993ecf/4232efb5-c25a-806c-9b31-001c5bc48539`

**ben.cassell@faire.com** (2026-11-25T20:05:22.132Z):
I’m not sure this impacts correctness if we use hashing, let’s pretend a version bump happens because we optimistically row lock, and we wake up…the hash approach would prevent any updates from being sent, so it’s nice if this works this way, but also not critical to functionality.

---

## 31. [Open] `last_failure_reason`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80d4-86a4-f6ab9d002cd1/4232efb5-c25a-8084-8d9c-001c9eabec94`

**rohit.bansal@faire.com** (2026-11-25T20:33:48.736Z):
I think `last_failure_reason` (could be converted to a log?) and `attempt_count` / `last_completed_attempt` could also be dropped for leanness?
If we want to keep it lean while still guarding against errors, we can keep `last_attempt_at` and `failure_count` maybe?

---

## 32. [Open] `hash_version`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8041-82e3-e44838a0435d/4252efb5-c25a-8016-a02b-001cfd6262ca`

**hanyu.yao@faire.com** (2026-11-27T02:29:40.738Z):
Drop `hash_version` by embedding the schema version directly in the hashed payload / prefix (e.g. `"$SCHEMA_VERSION:" + payload`, matching `SafetyKitPayloadFingerprinter`)

---

## 33. [Open] `Extra code...ay stable.`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-802a-a227-eed5bd6c931e/4212efb5-c25a-80ef-95e6-001c5a0acb58`

**chinmaya.nathany@faire.com** (2026-11-23T21:46:46.681Z):
I think we can exclude the AI Summarizer for this analysis, we don’t use it yet and its unclear if we ever will

---

## 34. [Open] `never cache failures`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8074-9102-c5325957df3b/41c2efb5-c25a-80cf-be3b-001c1127abaf`

**ben.cassell@faire.com** (2026-11-18T21:01:11.216Z):
Deferring or similar on failure means a Portkey outage blocks every product with a long description, including new creates.

Could we add an alert and a deterministic fallback such as truncation for creates?

---

## 35. [Open] `(b) have F...O_SHIPBOB.`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8024-8da9-e553ea849ce9/41c2efb5-c25a-80ca-b6f1-001c3bcf2c03`

**ben.cassell@faire.com** (2026-11-18T21:03:54.694Z):
I think this would be the preferred approach? Lowering the interval affects all brands?

---

## 36. [Open] `Retire 4 l...oductsJob,`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8015-9bc7-e24d998a623c/4212efb5-c25a-8012-91a5-001c413c0072`

**rohit.bansal@faire.com** (2026-11-23T22:17:00.376Z):
We will most likely be using these two jobs to also sync prepack products to ShipBob (we are currently working on this as an urgent project). We should just co-ordinate before these jobs are retired and make sure the sync works for prepacks too.

---

## 37. [Open] `Option (b)...t cutover.`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-801c-a0d0-c447845a421e/41c2efb5-c25a-8015-9a1c-001cc6623bc6`

**ben.cassell@faire.com** (2026-11-18T21:10:00.557Z):
I think this seems like it works well? The 79K pushes are spread out by the per-brand cap and the rollout, it fixes existing drift, and it removes the barcode-setting split.

---

## 38. [Open · Suggested Edit] `Atomic pen...ries/DLQs.`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80c5-b783-c319ccbe7d2f/42b2efb5-c25a-816b-92cf-001c8360f00d`

**hanyu.yao@faire.com** (2026-12-03T00:34:39.628Z):
Rename `fulfillment_product_sync_states` to `fulfillment_product_vendor_sync_states` in Section 4.3.

---

## 39. [Resolved] `Required e...if chosen:`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8083-bf1f-f0252ec04038/4212efb5-c25a-80e6-a2c3-001cffff25f8`

**chinmaya.nathany@faire.com** (2026-11-23T21:40:01.671Z):
Can we get a little more concrete on the incremental eng-work required to support this and how it’ll work?

I don’t think the load is a concern here, more eng-work so would be good to orient. this around that and make it more readable. High-level details are fine

**hanyu.yao@faire.com** (2026-11-24T16:27:16.217Z):
Required engineering work, if chosen:
updated - lmk if this is still unclear. thanks!

---

## 40. [Resolved] `A separate...1.2 below.`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-80b2-b383-d4162e2b1f9d/4212efb5-c25a-804b-bc51-001c168ab5f3`

**chinmaya.nathany@faire.com** (2026-11-23T21:49:58.954Z):
Any proposal on the name for the new table?

**hanyu.yao@faire.com** (2026-11-24T15:53:14.049Z):
nice catch! thanks - added proposed table name: `fulfillment_product_sync_states`

---

## 41. [Resolved] `Proposed`
- **Discussion ID**: `discussion://41b2efb5-c25a-8048-8abd-e1cd324b012c/41b2efb5-c25a-8020-8600-f4ca91e7083d/4232efb5-c25a-80ad-9bf4-001cbed8b82e`

**chinmaya.nathany@faire.com** (2026-11-25T19:49:14.795Z):
Is this at the product level or the option level? Does it need to join to FPVM or no?
