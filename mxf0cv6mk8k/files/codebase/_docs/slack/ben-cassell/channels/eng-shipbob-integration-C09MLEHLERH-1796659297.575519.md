# #eng-shipbob-integration Thread (1796659297.575519)

Channel: #eng-shipbob-integration (C09MLEHLERH)

=== THREAD PARENT MESSAGE ===
From: Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
Time: 2026-12-07 11:01:37 EST
Message TS: 1796659297.575519
> Hey <@U03N08SLTHC|Chinmaya Nathany> <@U0BJPNWKRDY|Ben Cassell> , gentle bump on the `shipping` replica migrations PR (<https://github.com/faire/backend/pull/334339|github.com/faire/backend/pull/334339>)! All the feedback has been addressed and would appreciate a quick look/stamp when you have a chance. Thanks :thanks:
> Thread: 16 replies (latest: 2026-12-07 17:25:46 EST)
> Reactions: stamp (1)
> App notification from App (https://github.com/faire/backend/pull/334339): • *Linear:* <https://linear.app/faire/issue/FBF-345537/m12-shippingdb-add-crdb-migrations-for-replica-tables|FBF-345537>
> • *Eng Design:* <https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c|Product Replication to Shipping> (Sec 2.1 & 3.1.1)
> Adds CRDB-only replica tables (`products`, `product_options`, `product_option_variations`, `product_option_case_measurements`, `product_option_fulfillment_preferences`, `product_option_fulfillment_barcodes`, `product_option_prices`) in `shipping` so follow-up PRs can replicate FBF-brand catalog data locally and eliminate `listProducts` / `getProductOptionFulfillmentPreferences` RPCs to `catalogs` on the fulfillment product sync path.
>
> ---
>
> Co-Authored-By: Cursor <mailto:cursoragent@cursor.com|cursoragent@cursor.com>  
> Co-Authored-By: Hanyu Yao <mailto:hanyu.yao@faire.com|hanyu.yao@faire.com>

=== THREAD REPLIES (16 of 16 replies) ===

--- Reply 1 of 16 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-07 11:14:00 EST
Message TS: 1796660040.441889
> I’ve :stamp: it, once <@U03N08SLTHC|Chinmaya Nathany> is happy with it then the process is “run migrations using the PR’s tool” and then merge, in that order
> Reactions: bufo-heart (1)

--- Reply 2 of 16 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-07 11:14:22 EST
Message TS: 1796660062.325789
> The migrations should be very quick to run given that it’s just spawning the new tables

--- Reply 3 of 16 ---
From: Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
Time: 2026-12-07 12:05:28 EST
Message TS: 1796663128.951079
> Thanks, I left a comment here
> <https://github.com/Faire/backend/pull/334339#discussion_r4828995863|https://github.com/Faire/backend/pull/334339#discussion_r4828995863>
>
> Prices I think I know what we use them for - what do we use case measurements for?

--- Reply 4 of 16 ---
From: Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
Time: 2026-12-07 12:19:35 EST
Message TS: 1796663975.158619
> There’s a daily job in shipping that syncs warehouse-measured case dimensions from ShipBob back to catalogs and today it calls catalogs.listProducts for every FBF brand just to check whether the dimensions changed, and only writes back to catalogs when there’s an actual diff
> that diff becomes a local CRDB read (only calling catalogs on actual changes) after replicating case_measurements into shipping so that we can retire the remaining listProducts read paths completely

--- Reply 5 of 16 ---
From: Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
Time: 2026-12-07 12:20:31 EST
Message TS: 1796664031.170159
> Got it, is there a world where we can send that information to catalogs and catalogs can decide whether or not to write?

--- Reply 6 of 16 ---
From: Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
Time: 2026-12-07 12:20:51 EST
Message TS: 1796664051.164129
> We can then avoid replicating measurements to shipping

--- Reply 7 of 16 ---
From: Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
Time: 2026-12-07 12:36:03 EST
Message TS: 1796664963.785419
> I think technically yes, though `catalogs` currently doesn’t have a lightweight diff-and-update endpoint; the only write path is `catalogs.updateProduct` (which runs per-product validation + primary DB write transactions). if we call that unconditionally every day for all FBF products would hammer `catalogs`’s primary DB for all the unchanged rows (~99%).
>
> so to push diff to catalogs we prob want to need to add a new async consumer or batch diff RPC on `catalogs`, but then that means asking `brand-platform` to own another FBF-specific ingestion path, and catalogs side (Kevin) actually just pushed back on `catalogs` owning custom FBF infra on another PR <https://github.com/Faire/backend/pull/334345|github.com/Faire/backend/pull/334345>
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

--- Reply 8 of 16 ---
From: Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
Time: 2026-12-07 14:10:34 EST
Message TS: 1796670634.309649
> I think the reason we needed to gate it is so catalogs didn’t send us events back which we re-sent to SB

--- Reply 9 of 16 ---
From: Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
Time: 2026-12-07 14:10:56 EST
Message TS: 1796670656.160959
> So I think probably just forwarding the dim/weights to catalogs is fine without even gating on diff

--- Reply 10 of 16 ---
From: Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
Time: 2026-12-07 15:41:02 EST
Message TS: 1796676062.759829
> but if we forward dims/weights to `catalogs` without diff in `shipping`and calls `catalogs.updateProduct` per product (which opens a primary DB write tx + runs full product validation), are we fine with calling `updateProduct` daily for all ~80K FBF products (even when ~99% are unchanged) ? should we check with catalogs team?

--- Reply 11 of 16 ---
From: Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
Time: 2026-12-07 16:05:14 EST
Message TS: 1796677514.215879
> I do think this is relatively standard for product integrations as well - so wouldn’t be too concerned about it at first glance - can we ask an agent to look at how common/rare this pattern is and if there are other examples of similar things happening?
>
> At first glance, this doesn’t concern me too much!
> Reactions: heavy_plus_sign (1)

--- Reply 12 of 16 ---
From: Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
Time: 2026-12-07 16:07:23 EST
Message TS: 1796677643.054139
> Great question + thought by the way, appreciate you thinking about it so deeply :raised_hands:
> Reactions: 100-percent (1)

--- Reply 13 of 16 ---
From: Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
Time: 2026-12-07 16:33:18 EST
Message TS: 1796679198.711579
> yeah I looked through all `catalogsServiceClient.updateProduct` callers across the repo and looks like there’s no existing pattern of unconditionally calling this api
> ex, `shop-integration` diffs/gates on changes before calling `updateProduct` rather than doing a full daily sweep of unchanged products (feels like a good reference)
>
> totally agree on we don’t need to over-index on it now though, I can drop `product_option_case_measurements` from the PR, and we can check the actual brand/product count and no-op `updateProduct` cost at later stages

--- Reply 14 of 16 ---
From: Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
Time: 2026-12-07 16:44:28 EST
Message TS: 1796679868.241139
> cursor quote just fyi
>
> > Looked into skipping the diff before calling `catalogsServiceClient.updateProduct` daily for `case_measurements`:
> > 1. Precedent: `FulfillmentSyncCaseMeasurementsTask` (24h) is the only timer-driven `updateProduct` caller in the repo, and it already diffs via `CaseMeasurementsDiffCalculator`. Other production callers (`shop-integration` content/image/POS sync, bulk upload, pricing parity) are event/API/backfill-driven and gate on diffs/change sets/masks.
> > 2. Server-side cost of a no-op `updateProduct` (mask = `options.caseMeasurements`): Even when measurements are unchanged, `ProductManager` opens a primary write tx, loads the product and all non-deleted options + inventory, and runs the full `ProductValidator` (`validateProductPostUpdate`). Because `CacheableEntitySessionEntityChangeListener` increments in-memory `version` on every `session.update`, Hibernate flushes `UPDATE`s to `products` and `product_options` (bumping `version`/`updated_at`), which triggers `ProductEvent`, `ProductOptionEvent`, `ProductUpdateSourceEvent`, `WireCacheRefreshEvent`, and an async search-index refresh (`DbCatalogProduct.updatedAt` is `CORE_DATA`). (`physical_measurements` and `product_change_history` are not written.)
> > 3. Volume: Today steady-state `updateProduct` volume is near zero. Unconditional daily fan-out would push one write RPC per matched product per enabled FBF brand in a single daily burst (the largest FBF brand alone has ~5.2k products / ~30.9k options; exact enabled brand count wasn’t queried since Snowflake/Datadog weren’t authed here).
> > Takeaway: Keeping a local diff basis (`product_option_case_measurements` in PR #334339) avoids turning a near-zero steady-state path into daily primary-DB writes + event/search-index fan-out across all FBF products. Happy to confirm the `UPDATE` + `ProductOptionEvent` behavior with a quick component test if helpful.

--- Reply 15 of 16 ---
From: Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
Time: 2026-12-07 17:21:15 EST
Message TS: 1796682075.591369
> the `case_measurements` has been removed - <https://github.com/Faire/backend/pull/334339|github.com/Faire/backend/pull/334339>
> Reactions: raised_hands (1)
> App notification from App (https://github.com/Faire/backend/pull/334339): • *Linear:* <https://linear.app/faire/issue/FBF-345537/m12-shippingdb-add-crdb-migrations-for-replica-tables|FBF-345537>
> • *Eng Design:* <https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c|Product Replication to Shipping> (Sec 2.1 & 3.1.1)
> Adds CRDB-only replica tables (`products`, `product_options`, `product_option_variations`, `product_option_fulfillment_preferences`, `product_option_fulfillment_barcodes`, `product_option_prices`) in `shipping` so follow-up PRs can replicate FBF-brand catalog data locally and eliminate `listProducts` / `getProductOptionFulfillmentPreferences` RPCs to `catalogs` on the fulfillment product sync path.
>
> ---
>
> Co-Authored-By: Cursor <mailto:cursoragent@cursor.com|cursoragent@cursor.com>  
> Co-Authored-By: Hanyu Yao <mailto:hanyu.yao@faire.com|hanyu.yao@faire.com>

--- Reply 16 of 16 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-07 17:25:46 EST
Message TS: 1796682346.680339
> Good exploration <@U0BSLKBG91A|Hanyu Yao>, thanks for looking into that
> Reactions: bufo-heart (1)
