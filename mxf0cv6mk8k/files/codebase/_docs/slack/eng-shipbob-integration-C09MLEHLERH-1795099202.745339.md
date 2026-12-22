# #eng-shipbob-integration Design Review Thread

- **Channel**: `C09MLEHLERH`
- **Thread TS**: `1795099202.745339`

---

**Thread in #eng-shipbob-integration (C09MLEHLERH)**, root message ts `1795099202.745339`. The tool returned all 25 replies ("There are no more messages in this thread").

---

### Root message

**From:** Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
**Time:** 2026-11-19 09:40:02 EST
**Message TS:** 1795099202.745339

> Hey team! I’ve updated and reorganized the Product Replication to Shipping design doc based on the first round of review feedbacks:
> <https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c>
> (The previous v1 draft is archived at the bottom of the page so historical comments stay preserved)
>
> Quick summary of what changed from v1:
> • Decoupled two-hop architecture (Sec 1): Hop 2 now runs a per-brand scheduled push to ShipBob, retiring the legacy event-triggered push/deactivation jobs.
> • Data volume & CRDB cost analysis (Sec 2.2): Added Snowflake/Datadog measurements comparing FBF-only vs. all brands
> • Clear recommended defaults vs. considered alternatives (Sec 0)
> • rollout & milestones (Sec 5)
> Starting a thread below to close on the key design decisions so we can kick it off :thread:
> Thread: 25 replies (latest: 2026-11-30 14:49:15 EST)
> Reactions: raised_hands (1)

---

### Replies

**Reply 1 of 25**
**From:** Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
**Time:** 2026-11-19 09:48:55 EST
**Message TS:** 1795099735.053319

> <@U0BJPNWKRDY|Ben Cassell> <@U03N08SLTHC|Chinmaya Nathany> <@U0146NNE8BG|Benjamin Klassen>  <@U09MBLW7AKS|Rohit Bansal> I’d like to get explicit alignment on the key design decisions listed below:
>
> • Data scope (Sec 2.2): FBF brands only (240 credentialed brands / ~79K products / ~174K options): Keeps storage (<1 GB), CRDB write load (<1%), and extra infra cost near zero, and keeps shipping’s boundary scoped to brands with ShipBob credentials.
> • Replica shape (Sec 3.1): Pure copy of catalogs data (tables keyed by Faire tokens) + explicit `FulfillmentProduct` / `FulfillmentItem` domain layer in code: Matches `shop-integration`’s `DbFaireBrandProduct` + match-table precedent, avoids needing a permanent `@ReplicatedEntityWriteEnforcerException`
> • Initial import (Sec 3.3.1): Synchronous event-payload pull via `InternalFetchEntityEventPayload`reusing the `BaseEnsureProductReplicationService` pattern already used by `carts` and `shop-integration`
> • Change detection (Sec 4.1.1): hash, enabling a local-only daily drift sweep (0 ShipBob/LLM calls) and catching setting/builder changes automatically
> does anyone feel differently about any of these? If I don’t hear objections or alternative preferences by Monday morning, I’ll lock these in as final and move ahead!
> Reactions: thank (1)

**Reply 2 of 25**
**From:** Benjamin Klassen <ben.klassen@faire.com> (U0146NNE8BG)
**Time:** 2026-11-19 10:33:35 EST
**Message TS:** 1795102415.475709

> Thanks for putting this together! This does a great job outlining the model and tradeoffs. Left a few comments in the doc
> Reactions: aww_thanks (1), thank (1)

**Reply 3 of 25**
**From:** Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
**Time:** 2026-11-19 14:10:50 EST
**Message TS:** 1795115450.384999

> :nod-yes: thanks for the review! I’ve updated the doc according to the feedbacks and replied to the comments in the doc - lmk what you think
> Reactions: nice (1)

**Reply 4 of 25**
**From:** Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
**Time:** 2026-11-23 09:00:02 EST
**Message TS:** 1795442402.255389

> Hi <@U03N08SLTHC|Chinmaya Nathany> <@U0146NNE8BG|Benjamin Klassen> <@U09MBLW7AKS|Rohit Bansal> <@U0BJPNWKRDY|Ben Cassell>, just wanted to check if we’re aligned on the proposed approach in the design doc, or if we need more time to discuss?
> Reactions: eyes (1)

**Reply 5 of 25**
**From:** Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
**Time:** 2026-11-23 12:02:30 EST
**Message TS:** 1795453350.058209

> Taking a look now, <@U09MBLW7AKS|Rohit Bansal> can you look too before planning? :pray:
> Reactions: tysm (1)

**Reply 6 of 25**
**From:** Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
**Time:** 2026-11-23 15:05:04 EST
**Message TS:** 1795464304.665759

> thanks <@U03N08SLTHC|Chinmaya Nathany> and <@U09MBLW7AKS|Rohit Bansal> - please lmk what you think about the proposed solution :thanks: happy to sync if helpful!
> Reactions: eyes (1)

**Reply 7 of 25**
**From:** Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
**Time:** 2026-11-23 16:54:21 EST
**Message TS:** 1795470861.251949

> Left some comments, thanks for putting it together and for the iteration on this - the attention to detail on the doc is great :raised_hands:
>
> Overall, I’m directionally aligned but want to get crisper/tighter on a few sections before we implement - I also think we can make the doc crisper + more readable/concise overall!
>
> Specifically:
> • The tradeoffs between replicating all brands and just FBF brands 
> • The data-model for the sync timestamps to ShipBob (I prefer to start lean here and build incrementally as needs arise)
> Reactions: claude-thanks (1)

**Reply 8 of 25**
**From:** Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
**Time:** 2026-11-24 12:03:20 EST
**Message TS:** 1795539800.946159

> Thanks for the feedback!!
>
> <@U03N08SLTHC|Chinmaya Nathany> while I’m working on making the doc more glanceable, I’ve replied to your comments and updated the doc accordingly - pls lmk what you think!
>
> in my understanding the main open question now is about how to detect changes: hash vs. timestamps. could we align on this in this Notion thread: <https://app.notion.com/p/Product-Replication-to-Shipping-Eng-Design-Doc-41b2efb5c25a80488abde1cd324b012c?d=4212efb5c25a80bcaec1001c034777d4&c=4222efb5c25a801ea263001da7c66909&source=copy_link#41b2efb5c25a80be8448ddf0d36f8d52|app.notion.com/p/Product-Repl…?d=…&c=…&…#…>(looping in <@U0BJPNWKRDY|Ben Cassell> too)? Quick recap:
>
> • with the ai summarizer cache excluded, hash is just 2 extra columns in sync table + hashing the `FulfillmentProduct` we already build and no extra cache table required
> • ts solution still have the main drawback as flagged (easy-to-miss manual bumps on setting/code changes + blind ~79K sweep re-pushes)
> please lmk your thoughts on that and / or whether anything else in section 0 needs more discussion. :thanks:
> Reactions: +1 (1), thank (1)

**Reply 9 of 25**
**From:** Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
**Time:** 2026-11-24 13:34:38 EST
**Message TS:** 1795545278.859139

> <@U0BSLKBG91A|Hanyu Yao> Thanks - added some more follow on comments
> Reactions: checking (1)

**Reply 10 of 25**
**From:** Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
**Time:** 2026-11-25 10:51:16 EST
**Message TS:** 1795621876.247809

> (I already left comments on the doc too, but I figured I’d chime in here for good measure as well, I think the hash column is worth it for preventing duplicate sends to Shipbob in a variety of circumstances, I elaborate more in the doc but there’s a few edge cases it will handle more cleanly than timestamps alone, and we’ll still be able to do forced resend if we’d like, we just need a feature flag / setting for that, e.g. `FORCE_SHIPBOB_PRODUCT_RESYNC` or similar that causes the “skip when hash hasn’t changed” logic to be ignored)

**Reply 11 of 25**
**From:** Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
**Time:** 2026-11-25 14:56:08 EST
**Message TS:** 1795636568.209779

> Hey, <@U0BSLKBG91A|Hanyu Yao> <@U0BJPNWKRDY|Ben Cassell>
>
> I left some more comments on the doc, some are open from before too.
>
> I am aligned at a high-level assuming <@U09MBLW7AKS|Rohit Bansal> is aligned with the data-model.
>
> I’d advocate towards starting lean (Eg: For product sync failures) as those parts are easy to iterate on
> Reactions: thank (2)

**Reply 12 of 25**
**From:** Rohit Bansal <rohit.bansal@faire.com> (U09MBLW7AKS)
**Time:** 2026-11-25 15:34:41 EST
**Message TS:** 1795638881.397259

> Yes also aligned with the data model at a high level thanks so much <@U0BSLKBG91A|Hanyu Yao> :pray::skin-tone-4:
> Left a few more comments
> Reactions: claude-thanks (1)

**Reply 13 of 25**
**From:** Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
**Time:** 2026-11-26 09:25:25 EST
**Message TS:** 1795703125.268429

> <@U09MBLW7AKS|Rohit Bansal> brings up a really good point about using `updated_at`, which is that if you have a transaction to update `last_synced_at`, it will always also update `updated_at`, which means that `updated_at` is always >= `last_synced_at` and if that’s a condition of your “dirty handling” job, it will fire non-stop forever.
>
> I think there’s a couple different ways this typically gets handled:
> • One is to move all your “sync state” off of the entity into its own join-table. There’s some existing code in the codebase for `core-sync-job` that provides a `DbTimestampIterator` that it manages in a completely separate table. This definitely works, I’m not sure it’s the approach we want here, but it’s at least an option.
> • Change the “dirty” indicator from the timestamp to a domain value (i.e. compute the hash when you modify the entity and store the current hash on the entity), and then the job uses a hash mismatch to fire instead of the timestamps.
> • Instead of using a polling job that looks for “dirty” rows to publish, instead just have transactions that update the entity fire a job transactionally. The job handler decides whether to push based on hash vs last synced hash (as usual), but also use the `DebouncerJobHandler` to coalesce all the jobs within a 15 minute window so we still get a “batching” effect and don’t send too many updates.

**Reply 14 of 25**
**From:** Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
**Time:** 2026-11-26 09:26:33 EST
**Message TS:** 1795703193.347789

> I personally like the sound of the `DebouncerJobHandler` offhand, it totally eliminates the need for the periodic “dirty entity” job, so all the considerations about `updated_at` / timestamp comparison go away entirely. I’m not 100% of the semantics of how it gets used though, so it may require some exploration to see if it’s appropriate or not.

**Reply 15 of 25**
**From:** Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
**Time:** 2026-11-26 09:26:37 EST
**Message TS:** 1795703197.775229

> I think Carts uses it for something?

**Reply 16 of 25**
**From:** Benjamin Klassen <ben.klassen@faire.com> (U0146NNE8BG)
**Time:** 2026-11-26 09:32:43 EST
**Message TS:** 1795703563.191829

> +1 on avoiding using the timestamp entity `updated_at` column for anything application-logic oriented. It’s generally an anti-pattern due to things like backfills that ends up hitting you with bugs down the line, and should be viewed as more of an database implementation-specific column like `id`
> Reactions: heavy_plus_sign (2)

**Reply 17 of 25**
**From:** Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
**Time:** 2026-11-26 09:34:16 EST
**Message TS:** 1795703656.111419

> ^ The domain value would also have that same benefit, getting rid of `updated_at` for logic, the downside versus job debouncing is you’ll need to make it such that the hash runs on all DB entity writes (which isn’t the worst thing imaginable, it just requires some extra lift and caution)

**Reply 18 of 25**
**From:** Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
**Time:** 2026-11-26 14:58:37 EST
**Message TS:** 1795723117.465179

> ^ following up on `updated_at` issue above:
> I think this comes down to two options depending on whether we need product-level filtering inside a brand
>
> we can
> • keep product-level filtering by adding a custom `last_updated_at` column (separate from Hibernate `updated_at`):
>     ◦ Pros: Hop 2 only hashes the specific products that changed within a brand
>     ◦ Cons: Hop 1 still has to write to the sync table on replica updates (dual write) + extra lift and caution to maintain the custom column
> • or, keep brand-level filtering only via per-brand `DebouncerJobHandler` + in-memory brand hash diff:
>     ◦ debounce by `Token<BRAND>` (not per-product, since `DebouncerJobHandler` is leading + trailing and bulk edits would still fire thousands of `IMMEDIATE` jobs against ShipBob’s rate limit). When the job runs it (will have to) hash _*all*_ products for that brand in memory and compare `curr_hash != last_synced_hash`.
>     ◦ Pros: there are existing patterns in `shop-integration`for ref (big pro)
>     ◦ Cons: Hop 2 needs to read and hash _*all*_ products of a triggered brand
>         ▪︎ the extra local DB reads and in-memory hashing CPU seem pretty much negligible tho so I think it’s acceptable
> will also update the doc with more details, but please lmk if anyone has a preference or concerns about either option
> Reactions: thank (1)

**Reply 19 of 25**
**From:** Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
**Time:** 2026-11-27 15:05:21 EST
**Message TS:** 1795809921.393349

> Hi <@U0BJPNWKRDY|Ben Cassell> <@U03N08SLTHC|Chinmaya Nathany> <@U0146NNE8BG|Benjamin Klassen> <@U09MBLW7AKS|Rohit Bansal> , I’ve replied to all the open comments and updated the design doc accordingly: <https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c|app.notion.com/p/…> If there’s anything I missed please lmk :pray:
>
> from my perspective it looks like we’re pre much aligned on the first 3 engineering decisions? and the only remaining one to double-check is the new decision 4 (Sec 4.2) mentioned above abt the `updated_at` ^
> • Data scope (2.2): option 1 - FBF brands only (with `shouldConsume` + `layout`-style `hasRelevantChanges`) 
> • Replica shape (3.1): option 1 - pure copy of catalogs tables (`DbShippingProduct*`) + code domain layer
> • Change detection (4.1.1): option 1 - desired-state hash (lean sync state table, AI summarizer excluded from v1)
> • Hop 2 trigger & filtering (4.2): option 1 - per-brand `DebouncerJobHandler` + in-memory brand hash diff _(dropping `last_updated_at`)_
> If there are no extra concerns, I’ll lock these 4 recommended options in and kick off the milestones :thanks-bounce:
> Reactions: eyes (1)

**Reply 20 of 25**
**From:** Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
**Time:** 2026-11-30 12:49:26 EST
**Message TS:** 1796060966.166669

> Hi all - <@U03N08SLTHC|Chinmaya Nathany> <@U0BJPNWKRDY|Ben Cassell> <@U0146NNE8BG|Benjamin Klassen> <@U09MBLW7AKS|Rohit Bansal> could everyone confirm if we’re aligned on the <https://app.notion.com/p/faire/Product-Replication-to-Shipping-Eng-Design-Doc-41b2efb5c25a80488abde1cd324b012c?source=copy_link#41b2efb5c25a80bd9ae7f75f54246458|Section 0 open engineering decisions> and whether the design doc is ready for official sign-off?
>
> In the meantime, since it sounds like we’re broadly aligned on the data scope (FBF brands only) and replica shape (pure copy of catalogs data), I’ve created the Milestone 1 Linear tickets (replicating FBF brand products/options/fulfillment preferences into `shipping` CRDB with zero production read changes yet) so we can keep momentum:
>
> • <https://linear.app/faire/issue/FBF-345536/m11-catalogs-extend-internalfetchentityeventpayloadaction-for-shipping|FBF-345536> M1.1 `[catalogs]`: Extend `InternalFetchEntityEventPayloadAction` (`@ShippingAccess`, fulfillment preferences support, batched product lookup)
> • <https://linear.app/faire/issue/FBF-345537/m12-shippingdb-add-crdb-migrations-for-replica-tables-and-import|FBF-345537> M1.2 `[shipping][db]`: CRDB migrations for the 3 replica tables + `initial_product_import_completed_at`
> • <https://linear.app/faire/issue/FBF-345538/m13-shipping-add-dbshippingproduct-replicated-entities-fbf-brand|FBF-345538> M1.3 `[shipping]`: `DbShippingProduct*` entities, FBF brand filter, and batch event consumers
> • <https://linear.app/faire/issue/FBF-345539/m14-shipping-implement-per-brand-initial-catalog-import-job-and|FBF-345539> M1.4 `[shipping]`: Per-brand initial catalog import job & onboarding hook (for ~240 existing FBF brands + future onboardings)
> • <https://linear.app/faire/issue/FBF-345540/m15-shipping-add-replica-vs-listproducts-parity-comparison-backfill|FBF-345540> M1.5 `[shipping]`: Replica vs. `listProducts` parity comparison backfill
> (Unless any concerns come up) I’ll start by aligning with catalogs side on the required `catalogs` changes first
>
> please lmk if there are any remaining concerns : )
> Reactions: eyes (1), aligned (1)

**Reply 21 of 25**
**From:** Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
**Time:** 2026-11-30 14:33:43 EST
**Message TS:** 1796067223.492179

> Hi Hanyu, all the decisions in that section align with my expectations. <@U0146NNE8BG|Benjamin Klassen> <@U09MBLW7AKS|Rohit Bansal> <@U03N08SLTHC|Chinmaya Nathany> do any of you feel differently about those selections?

**Reply 22 of 25**
**From:** Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
**Time:** 2026-11-30 14:34:12 EST
**Message TS:** 1796067252.467049

> (And thank you for creating those initial linear tickets + corresponding project, appreciate that!)
> Reactions: bufo-heart (1)

**Reply 23 of 25**
**From:** Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
**Time:** 2026-11-30 14:35:13 EST
**Message TS:** 1796067313.684659

> On 1.1, I’d align with <@U02M89VQYKS|Erick Dransch> before going to catalogs, I think we keep preferences separate intentionally (and limit to single products intentionally), but don’t have full context here
> Reactions: +1 (2)

**Reply 24 of 25**
**From:** Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
**Time:** 2026-11-30 14:40:46 EST
**Message TS:** 1796067646.308959

> thanks - I actually already started a thread in `#service-catalogs` <https://faire-wholesale.slack.com/archives/C045GHN7CSV/p1796064851592079|https://faire-wholesale.slack.com/archives/C045GHN7CSV/p1796064851592079> for 1.1 discussion about using `InternalFetchEntityEventPayloadAction` for onboarding backfill. I’ll loop Erick into that thread
> Reactions: raised_hands (1)

**Reply 25 of 25**
**From:** Benjamin Klassen <ben.klassen@faire.com> (U0146NNE8BG)
**Time:** 2026-11-30 14:49:15 EST
**Message TS:** 1796068155.946829

> The shape for replication and abstraction make sense to me :+1:
> Reactions: :+1: (1)
