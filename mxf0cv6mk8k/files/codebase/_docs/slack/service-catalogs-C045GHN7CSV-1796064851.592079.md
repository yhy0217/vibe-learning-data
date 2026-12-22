# #service-catalogs Alignment Thread

- **Channel**: `C045GHN7CSV`
- **Thread TS**: `1796064851.592079`

---

**Thread in #service-catalogs (C045GHN7CSV), root TS 1796064851.592079. 46 replies.**

---

### Root message

**Author:** Hanyu Yao (U0BSLKBG91A), hanyu.yao@faire.com
**Time:** 2026-11-30 13:54:11 EST
**TS:** 1796064851.592079

> hey team! we're working on selectively replicating FBF brand product data from `catalogs` into `shipping` (<https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c|Design Doc>), and for per-brand initial import we'd like to follow the `carts` / `shop-integration` pattern via `InternalFetchEntityEventPayloadAction`
> Before putting up PRs, wanted to quickly check a few things for the required changes on the `catalogs` side
> • adding `@ShippingAccess` to `InternalFetchEntityEventPayloadAction`
> ◦ traffic is only initial import (~240 existing FBF brands once + future FBF onboardings) and no live reads. any QPS/concurrency guardrails we should follow since it uses `callPrimaryReadOnly`?
> • supporting `ProductOptionFulfillmentPreferencesEvent`
> ◦ since `DbCatalogProductOptionFulfillmentPreferences` isn't in `token.proto` (`Token.Type`), we're considering adding `PRODUCT_OPTION_FULFILLMENT_PREFERENCES` to `token.proto` to keep the change minimal and reuse `FetchEntitiesRequest`. pls lmk if anyone prefers extending the request a different way instead
> • _(Optional)_ since we'll be fetching up to 250 products/page, okay to also batch `PRODUCT` lookups with `ProductQueries.findByTokens` (matching `PRODUCT_OPTION`) instead of per-token `findByTokenOrNull`?
> any thoughts or concerns? I'd be happy to put up PRs for the changes above once we align. thanks!
> Thread: 46 replies (latest: 2026-12-10 18:03:50 EST)

---

### Replies

**Reply 1 of 46**
**Author:** Hanyu Yao (U0BSLKBG91A)
**Time:** 2026-11-30 13:54:24 EST
**TS:** 1796064864.579079

> +cc <@U03N08SLTHC|Chinmaya Nathany> <@U0BJPNWKRDY|Ben Cassell> for viz

**Reply 2 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 13:56:06 EST
**TS:** 1796064966.318429

> Why do you need to use that level of responsiveness? Using that endpoint effectively _removes_ async updates and would cause unecessary load on catalogs. Is thre another approach to do this instead? That's a huge burden on catalogs

**Reply 3 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 13:58:47 EST
**TS:** 1796065127.281699

> It wasn't written in the slack message, but is the goal here that you would use this as the "backfill" position so that you can sync products from catalogs _when_ they sign up for FBF?
> Reactions: nod-yes (1)

**Reply 4 of 46**
**Author:** Hanyu Yao (U0BSLKBG91A)
**Time:** 2026-11-30 14:09:33 EST
**TS:** 1796065773.488339

> yes exactly ongoing updates will still be 100p async via Kafka and we're only trying to solve the initial "backfill" when a brand signs up for FBF
>
> We don't need synchronous / primary-DB responsiveness at all but only looked at `InternalFetchEntityEventPayloadAction` because it can lets us programmatically trigger an import on FBF signup, reuse our kafka consumer write path with versioned events, and know when the brand is done importing
>
> totally open to a lighter async approach if that's better for `catalogs` though, is there a more recommended pattern instead on the `catalogs` side?

**Reply 5 of 46**
**Author:** Hanyu Yao (U0BSLKBG91A)
**Time:** 2026-11-30 14:42:48 EST
**TS:** 1796067768.392229

> + looping <@U02M89VQYKS|Erick Dransch> in as well for context on preferences / how catalogs prefers handling per-brand initial syncs. Thanks!

**Reply 6 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 14:43:51 EST
**TS:** 1796067831.099259

> <!subteam^S0653QG6S7N> I wonder if we should consider building something that has catalogs asynchronously push the events instead of this? The path was _intended_ to be for one-off event syncs, e.g. carts needs a few items for a checkout.

**Reply 7 of 46**
**Author:** Erick Dransch (U02M89VQYKS), erick.dransch@faire.com
**Time:** 2026-11-30 14:44:47 EST
**TS:** 1796067887.676809

> catching up on these two threads sorry there's a lot of text here.

**Reply 8 of 46**
**Author:** Emily Despas (U05M2T5CDD5), emily.despas@faire.com
**Time:** 2026-11-30 14:45:27 EST
**TS:** 1796067927.779109

> at first glance, why is this not a service targeted publishable entity backfill?

**Reply 9 of 46**
**Author:** Emily Despas (U05M2T5CDD5), emily.despas@faire.com
**Time:** 2026-11-30 14:46:26 EST
**TS:** 1796067986.169529

> i.e. why do we need a pull at all if this is fetching an event

**Reply 10 of 46**
**Author:** Hanyu Yao (U0BSLKBG91A)
**Time:** 2026-11-30 14:58:08 EST
**TS:** 1796068688.168669

> yeah for the one-time seed of the existing FBF brands a service-targeted `PublishableEntityBackfill` would totally work
> but we also need a programmatic trigger for future FBF signups so it can automatically backfill that brand without a manual Backfila run and know when it's done before kicking off the initial ShipBob push (which `PublishableEntityBackfill` can't do since it's manual based on my understanding?)
>
> if `catalogs` prefers push over pull as long as it's a programmatic trigger that can achieve the goal above I think we can defn work with that

**Reply 11 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 14:58:38 EST
**TS:** 1796068718.263329

> I think we should consider _something_ that acts as the backfill does and does the publish instead of this RPC being used like you've suggested.
> Reactions: heavy_plus_sign (1)

**Reply 12 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 14:59:17 EST
**TS:** 1796068757.027239

> and it does feel like something that can be generalized fairly easily from the backfill into an EP that schedules/runs a task. But the hard part would become status checs if needed or things like that

**Reply 13 of 46**
**Author:** Hanyu Yao (U0BSLKBG91A)
**Time:** 2026-11-30 15:13:46 EST
**TS:** 1796069626.613579

> makes sense - and for status tracking in our specific case, we don't need a full status-check API but just something as simple as the async job finishing for that brand and emitting a lightweight completion event (or callback) should be plenty
>
> just wondering for the scope here, are we thinking of a small, `catalogs`-scoped EP + async job just for this use case, or a more generalized solution (where status/completion handling would need to be general too)?

**Reply 14 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 15:14:28 EST
**TS:** 1796069668.400109

> I'm not comfortable using the existing API for this as it stands.

**Reply 15 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 15:15:55 EST
**TS:** 1796069755.782149

> and I think we should do it generally rather than specifically since it should be reasonable to do generally rather than specifically given the functionality already exists. I'd expect it to be similar to the `AllBrandsJob` pattern that does a fan our over jobs.
> Reactions: +1 (1)

**Reply 16 of 46**
**Author:** Emily Despas (U05M2T5CDD5), emily.despas@faire.com
**Time:** 2026-11-30 15:42:43 EST
**TS:** 1796071363.439129

> why do we need the completion signal here at all?

**Reply 17 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 15:43:43 EST
**TS:** 1796071423.055769

> I don't think we would in most cases, feels like something that would be fire-and-forget?

**Reply 18 of 46**
**Author:** Emily Despas (U05M2T5CDD5), emily.despas@faire.com
**Time:** 2026-11-30 15:44:16 EST
**TS:** 1796071456.245809

> I would point to `CatalogsDeleteBrandTranslationOverridesEventConsumer` as prior art here. its triggered by a `DeleteBrandTranslationOverridesEvent` event, causes jobs to run in catalogs and those fire downstream events as necessary
> Reactions: nice (1)

**Reply 19 of 46**
**Author:** Emily Despas (U05M2T5CDD5), emily.despas@faire.com
**Time:** 2026-11-30 15:44:28 EST
**TS:** 1796071468.088819

> there's no status or completion signal required

**Reply 20 of 46**
**Author:** Emily Despas (U05M2T5CDD5), emily.despas@faire.com
**Time:** 2026-11-30 15:46:27 EST
**TS:** 1796071587.121229

> this feels very similar to that. some FbfSignup event happens, or something other trigger like the `BrandEvent` including/changing some kind of `FbF` flag triggers the republish job in catalogs, and no rpc or completion signal is required. you just trigger the required event and expect the system to eventually be consistent
> Reactions: nod-yes (1)

**Reply 21 of 46**
**Author:** Hanyu Yao (U0BSLKBG91A)
**Time:** 2026-11-30 17:03:11 EST
**TS:** 1796076191.606859

> :thanks-bounce: all for the guidance!
> to quickly summarize / align on the direction we'll go with instead of pulling via existing RPC `InternalFetchEntityEventPayloadAction`:
> • follow `CatalogsDeleteBrandTranslationOverridesEventConsumer` and use an event-triggered async republish flow in `catalogs` → reading from replica and publishing events directly to `shipping` via `DirectEventPublisher`
> • will reuse the above flow for both future FBF signups + the one-time throttled seed of existing FBF brands so that there's only one single path to maintain
> please lmk if there are any other suggestions or concerns

**Reply 22 of 46**
**Author:** Erick Dransch (U02M89VQYKS), erick.dransch@faire.com
**Time:** 2026-11-30 17:05:02 EST
**TS:** 1796076302.471319

> I'm not thrilled with this proposal because it requires catalogs to know about shipping services' internal decisions about what to replicate. Like it's shipping's choice not to replicate this data while a brand isn't fbf, why should catalogs know it needs to push that data when a brand onboards?

**Reply 23 of 46**
**Author:** Erick Dransch (U02M89VQYKS), erick.dransch@faire.com
**Time:** 2026-11-30 17:05:13 EST
**TS:** 1796076313.517589

> but I concede I don't have a better solution off the top of my head

**Reply 24 of 46**
**Author:** Emily Despas (U05M2T5CDD5), emily.despas@faire.com
**Time:** 2026-11-30 17:07:06 EST
**TS:** 1796076426.899109

> > because it requires catalogs to know about shipping services' internal decisions about what to replicate
> would this be better as a more 'blind' thing, like a programmatic 'republish products for brand x' event?

**Reply 25 of 46**
**Author:** Erick Dransch (U02M89VQYKS), erick.dransch@faire.com
**Time:** 2026-11-30 17:07:50 EST
**TS:** 1796076470.836729

> maybe, but then it's potentially a huge blast of data into kafka which historically has also caused congestion in other services At least a backfill you can easily modulate the rate if issues begin to occur

**Reply 26 of 46**
**Author:** Erick Dransch (U02M89VQYKS), erick.dransch@faire.com
**Time:** 2026-11-30 17:08:11 EST
**TS:** 1796076491.757219

> hmm

**Reply 27 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 17:08:20 EST
**TS:** 1796076500.385359

> it'd be a direct publish, not via kafka <@U02M89VQYKS|Erick Dransch>

**Reply 28 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 17:08:33 EST
**TS:** 1796076513.029989

> but still, potentially a lot of events to `shipping` in this case

**Reply 29 of 46**
**Author:** Erick Dransch (U02M89VQYKS), erick.dransch@faire.com
**Time:** 2026-11-30 17:08:35 EST
**TS:** 1796076515.770339

> no

**Reply 30 of 46**
**Author:** Erick Dransch (U02M89VQYKS), erick.dransch@faire.com
**Time:** 2026-11-30 17:08:47 EST
**TS:** 1796076527.177709

> > I'm not thrilled with this proposal because it requires catalogs to know about shipping services' internal decisions about what to replicate. Like it's shipping's choice not to replicate this data while a brand isn't fbf, why should catalogs know it needs to push that data when a brand onboards?

**Reply 31 of 46**
**Author:** Emily Despas (U05M2T5CDD5), emily.despas@faire.com
**Time:** 2026-11-30 17:09:59 EST
**TS:** 1796076599.326559

> wasn't platform talking in a recent eng all hands about having more backpressure signals for workloads like this?

**Reply 32 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 17:10:50 EST
**TS:** 1796076650.233609

> isn't the suggestion that the flow is:
> 1. Brand onboards to fbf with shipping service
> 2. shipping notifies catalogs "hey give me all of brand X products"
> 3. catalogs → triggers backfill that publishes events via *RPC* catalogs → shipping for all products for brand _once_
> 4. simultaneously, shipping starts replicating the events that get published in the mean time in its `ProductEvent` consumer
> Reactions: nod-yes (1)

**Reply 33 of 46**
**Author:** Erick Dransch (U02M89VQYKS), erick.dransch@faire.com
**Time:** 2026-11-30 17:13:28 EST
**TS:** 1796076808.805489

> so a new RPC for step (2)? That seems more reasonable, yeah.

**Reply 34 of 46**
**Author:** Emily Despas (U05M2T5CDD5), emily.despas@faire.com
**Time:** 2026-11-30 17:14:38 EST
**TS:** 1796076878.736929

> doesn't need to be an RPC, could easily be an event

**Reply 35 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 17:15:23 EST
**TS:** 1796076923.675789

> the RPC already exists today

**Reply 36 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 17:15:31 EST
**TS:** 1796076931.235599

> oh sorry, my mistake

**Reply 37 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 17:15:43 EST
**TS:** 1796076943.697499

> I thought you meant 3, but yeah either event or RPC for 2

**Reply 38 of 46**
**Author:** Erick Dransch (U02M89VQYKS), erick.dransch@faire.com
**Time:** 2026-11-30 17:15:58 EST
**TS:** 1796076958.633969

> sounds good I'm aligned
> Reactions: nice-2 (1)

**Reply 39 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-11-30 17:16:31 EST
**TS:** 1796076991.618969

> btw this sounds like it might be useful for shop-integration, too… <@U03UTDYMUFN|Kara Dietz> :thinking_face:

**Reply 40 of 46**
**Author:** Hanyu Yao (U0BSLKBG91A)
**Time:** 2026-12-04 12:38:08 EST
**TS:** 1796405888.569329

> Hi all I put up a PR for the generic per-brand async republish flow we discussed above: <https://github.com/Faire/backend/pull/334345|github.com/Faire/backend/pull/334345>
>
> One small open question about the PR: we're reusing `@ForBackfillOnly DirectEventPublisher` from an SQS job handler (rather than a Backfila class), pls let me know if that looks fine or if we'd prefer a separate qualifier.
>
> would appreciate a look if you have a chance, thanks!
> App notification from App (https://github.com/Faire/backend/pull/334345): • *Linear:* <https://linear.app/faire/issue/FBF-345536/m11-catalogs-add-generic-per-brand-async-catalog-republish-flow-via|FBF-345536>
> • *Eng Design:* <https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c|Product Replication to Shipping> (Sec 3.3.1)
>
> *Why*
>
> Downstream services that selectively replicate a subset of brands (starting with `shipping` for FBF, and reusable by `shop-integration`) need a way to seed a single brand's catalog entities on demand without pulling synchronously from `catalogs` primary DB (`InternalFetchEntityEventPayloadAction`) or broadcasting to global Kafka streams.
>
> *Changes*
>
> Per `#service-catalogs` alignment, this introduces a generic, fire-and-forget `RepublishBrandCatalogEvent` that fans out replica reads via chunked SQS jobs (following `CatalogsDeleteBrandTranslationOverridesEventConsumer`) and delivers only the requested entity streams directly to `targetServiceName` via `DirectEventPublisher` (with per-entity-type `excludedConsumerNames` so cal...

*[Note: this message is truncated in the tool output itself; the Slack read did not return the remainder.]*

**Reply 41 of 46**
**Author:** Hanyu Yao (U0BSLKBG91A)
**Time:** 2026-12-09 11:29:38 EST
**TS:** 1796833778.656819

> FYI shared a quick design sketch on  for the generic `core-events` + `Backfila` approach <@U01BHKJ76QG|Kevin Brightwell> suggested (for a more generic, platform-level solution about how `shipping` triggers per-brand backfills from `catalogs`): <https://github.com/Faire/backend/pull/334345#issuecomment-7534035778|github.com/Faire/backend/pull/334345#…>
>
> pls lmk if have any feedback or thoughts
> App notification from App (https://github.com/Faire/backend/pull/334345#issuecomment-7534035778): > <https://github.com/hanyuyao|@hanyuyao> / <https://github.com/becassel|@becassel> Following up properly here—sorry for dropping raw Cursor notes earlier while I was context-switching!
> > Thanks for moving this off an event onto an RPC, and for thinking through the risks in your reply above. I completely agree that callers shouldn't pass raw `sqlFilter` strings and that a full-table PK scan on `products` is a non-starter. That said, I still want us to build this in `core-events` rather than as a `catalogs`-specific RPC and SQS pipeline:
> > 1. We've gone down the per-service copy-paste path before with `InternalFetchEntityEventPayloadAction` (duplicated across `catalogs`, `crm`, and `backend`), and other services are going to want filtered entity backfills too.
> > 2. On the ownership side, `brand-platform` doesn't have bandwidth to build this right now, and we also can't take on owning/operating custom republish queues and jobs inside `catalogs`. `catalogs` owning a small filter definit...

*[Note: this message is truncated in the tool output itself; the Slack read did not return the remainder.]*

**Reply 42 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-12-09 11:33:44 EST
**TS:** 1796834024.839199

> mind throwing this into a doc we can comment on? :slightly_smiling_face:
> Reactions: nod-yes (1)

**Reply 43 of 46**
**Author:** Hanyu Yao (U0BSLKBG91A)
**Time:** 2026-12-09 11:44:46 EST
**TS:** 1796834686.648289

> <https://app.notion.com/p/faire/M1-1-Named-Filtered-Event-Backfill-RPC-core-events-Backfila-4312efb5c25a80669745eee868634206?source=copy_link|app.notion.com/p/faire/M1-1-Named-F…?source=copy_link>
> currently putting under the shipping project design doc as a subpage but pls lmk if there's any better place it should be moved to

**Reply 44 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-12-09 11:45:02 EST
**TS:** 1796834702.805229

> nah that's great, we just need a temp place to discuss :slightly_smiling_face:
> Reactions: nod-yes (1)

**Reply 45 of 46**
**Author:** Kevin Brightwell (U01BHKJ76QG), kevin.brightwell@faire.com
**Time:** 2026-12-09 12:16:26 EST
**TS:** 1796836586.138499

> Approach is close for me, I left some comments : )
> Reactions: bufo-heart (1)

**Reply 46 of 46**
**Author:** Hanyu Yao (U0BSLKBG91A)
**Time:** 2026-12-10 18:03:50 EST
**TS:** 1796943830.984419

> updated the doc to address all the comments, I think we're aligned on almost everything now : ) mainly only quick things left to check:
> 1. PR roadmap
> 2. Open question #4
> pls feel free to add more comments and/or lmk if this looks good to sign off and start actual impl. thanks

---

The thread has no further messages. Two replies (40 and 41) were cut off inside the Slack read output itself, so their full text isn't available here. Mentions appear in the raw `<@ID|Name>` form the API returned, and links are shown in their raw form.
