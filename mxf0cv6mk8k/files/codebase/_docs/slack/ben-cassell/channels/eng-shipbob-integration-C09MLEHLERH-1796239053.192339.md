# #eng-shipbob-integration Thread (1796239053.192339)

Channel: #eng-shipbob-integration (C09MLEHLERH)

=== THREAD PARENT MESSAGE ===
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-02 14:17:33 EST
Message TS: 1796239053.192339
> Hey team, all of the main code for the new ShipBob retry flow is now merged. I’m monitoring for it to go live to prod / be consistent across our deploy environments, and then we can start rollout.
>
> There’s two separate components to the rollout plan, fulfillment requests for brands, and fulfillment requests for batches (because we have to key their settings separately). We’ll start with the brand-only case and turn them on slowly to make sure we haven’t broken anything for them:
>
> 1. Roll out 100% to staging + prerelease (no visible expected impact, just releasing for environmental consistency).
> 2. Override small numbers of selected brands to inspect. Let this run for a bit.
> 3. Once we’re satisfied everything is working as expected we can expand until we’re at 100%.
> Next is for batches:
>
> 1. Once we know that brands are working as expected, we can turn the toggle for batches on.
> 2. We’re just using a single direct value for batches as the volume is so low, we’d have no reliable way to test otherwise.
> 3. We can inspect some traffic as it happens, and if we see any problems we’ll turn it back off.
> 4. Otherwise, we leave it turned on and continue monitoring.
> Once we’re happy the full rollout is stable, we can delete the legacy code paths.
> Thread: 17 replies (latest: 2026-12-04 18:29:38 EST)
> Reactions: +1 (2), raised_hands (2), +1::skin-tone-4 (2), raised_hands::skin-tone-4 (2)

=== THREAD REPLIES (17 of 17 replies) ===

--- Reply 1 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-02 14:17:41 EST
Message TS: 1796239061.791119
> cc: <@U03N08SLTHC|Chinmaya Nathany> <@U09MBLW7AKS|Rohit Bansal> <@U04B69TNXMF|Alexandre Bisson> <@U09LRAQ4TMF|Vihang M>

--- Reply 2 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-03 10:08:42 EST
Message TS: 1796310522.876879
> Okay, staging + prerelease rollout all looks good and the code is stable across all environments now. <@U03N08SLTHC|Chinmaya Nathany> <@U09MBLW7AKS|Rohit Bansal> we should enable this today for a limited set of production brands, preferably one or more small / mid-sized brand with just enough volume that we can see it working (or not) but also not high enough volume that if it isn’t working that it causes a major problem.
> Reactions: raised_hands::skin-tone-4 (2), bufo-excited (2)

--- Reply 3 of 17 ---
From: Rohit Bansal <rohit.bansal@faire.com> (U09MBLW7AKS)
Time: 2026-12-03 10:27:17 EST
Message TS: 1796311637.595929
> Awesome sounds good thanks Ben :pray::skin-tone-4:
> Any candidates in mind that have a relatively high weekly order volume? As we scale we can also pick brands who have higher exception rates to test that part of the flow.

--- Reply 4 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-03 10:39:55 EST
Message TS: 1796312395.019909
> Just looking up some data right now.

--- Reply 5 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-03 13:44:58 EST
Message TS: 1796323498.384609
> | *Brand* | *Token* | *Req/day* | *Active days /30* | *Multi-box* | *Billing miss* | *Batched* | *GMV rank (Faire / ShipBob)* | *Churn* |
> | --- | --- | --- | --- | --- | --- | --- | --- | --- |
> | Lady May Tallow | b_nbzwmr9swr | 9.7 | 24 | 33 (11.3%) | 14/25 (56%) | 0 | 671 / 22 | Green |
> | Dyce Games | b_ddvc8mbc6w | 6.8 | 23 | 9 (4.4%) | 19/25 (76%) | 0 | 3,897 / 102 | Green |
> | Valente Pasta | b_93hvp6re5r | 4.4 | 23 | 25 (19.1%) | 10/14 (71%) | 0 | 2,397 / 71 | Green |
> | Deep Steep Clean Beauty | b_clze9e5jj5 | 8.9 | 24 | 10 (3.7%) | 22/37 (59%) | 0 | 1,377 / 47 | Green |
> | Yiayia and Friends US | b_f4m3ufd9sr | 10.4 | 25 | 32 (10.3%) | 15/28 (54%) | 0 | 831 / 29 | Green |

--- Reply 6 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-03 13:47:58 EST
Message TS: 1796323678.981779
> Maybe `Lady May Tallow` and/or `Dyce Games` as two initial brands to go with? About 10 and 7 requests per day respectively, and LMT has 1 multibox order and about 5 retries per day, while DG has a very high missed billing rate which means retries :+1:
> Reactions: +1 (1), aligned (2)

--- Reply 7 of 17 ---
From: Rohit Bansal <rohit.bansal@faire.com> (U09MBLW7AKS)
Time: 2026-12-03 14:37:38 EST
Message TS: 1796326658.559519
> Sounds good

--- Reply 8 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-03 15:41:40 EST
Message TS: 1796330500.818789
> I’ve added the following 12 Datadog monitors:
>
> • Push backlog is growing: <https://app.datadoghq.com/monitors/351170648|app.datadoghq.com/monitors/351170648>
> • Saved box waiting too long to be created: <https://app.datadoghq.com/monitors/351172007|app.datadoghq.com/monitors/351172007>
> • Box excluded from the push: <https://app.datadoghq.com/monitors/351172176|app.datadoghq.com/monitors/351172176>
> • Shipped webhook dropped a box: <https://app.datadoghq.com/monitors/351172911|app.datadoghq.com/monitors/351172911>
> • Push job found no fulfillment order: <https://app.datadoghq.com/monitors/351173409|app.datadoghq.com/monitors/351173409>
> • Push job is erroring: <https://app.datadoghq.com/monitors/351173601|app.datadoghq.com/monitors/351173601>
> • Push job dead-lettered: <https://app.datadoghq.com/monitors/351173662|app.datadoghq.com/monitors/351173662>
> • Push queue is falling behind: <https://app.datadoghq.com/monitors/351173984|app.datadoghq.com/monitors/351173984>
> • Push sweeper stalled: <https://app.datadoghq.com/monitors/351174080|app.datadoghq.com/monitors/351174080>
> • Webhook returning 5xx: <https://app.datadoghq.com/monitors/351174203|app.datadoghq.com/monitors/351174203>
> • Delivery dropped by the push job: <https://app.datadoghq.com/monitors/351174552|app.datadoghq.com/monitors/351174552>
> • Billing for saved boxes doesn’t add up: <https://app.datadoghq.com/monitors/351174653|app.datadoghq.com/monitors/351174653>
>

--- Reply 9 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-03 15:41:56 EST
Message TS: 1796330516.103679
> Any objections?

--- Reply 10 of 17 ---
From: Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
Time: 2026-12-03 15:44:08 EST
Message TS: 1796330648.095309
> Good to create and iterate if they become noisy, can bias towards extra monitoring to start and tune down as we gain confidence - thanks for putting this together
> Reactions: np2 (1)

--- Reply 11 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-03 15:53:39 EST
Message TS: 1796331219.843269
> Will ping the OnDuty in case there’s noise

--- Reply 12 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-03 15:53:54 EST
Message TS: 1796331234.677139
> I imagine some of the “No data” ones will potentially fire prior to the rollout

--- Reply 13 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-03 16:34:42 EST
Message TS: 1796333682.840019
> The setting (<https://www.faire.com/admin2/eng/settings/ENABLE_SHIPBOB_WEBHOOK_SAVES_BOXES_FOR_BRANDS_261202/edit|faire.com/admin2/…/edit>) is overridden for Lady May Tallow (`b_nbzwmr9swr`) in Prod. :fingers-crossed:
> Reactions: lfg (1)

--- Reply 14 of 17 ---
From: Rohit Bansal <rohit.bansal@faire.com> (U09MBLW7AKS)
Time: 2026-12-04 17:06:06 EST
Message TS: 1796421966.601769
> Seems like it's working for Lady May Tallows first few orders once we fixed the completed state issue?
> How do we feel about adding 1-2 more brands today or on Monday so we can get more signal by mid next week?
> Since we have a 2-3 day lag between the orders syncing and us getting the webhooks
> Reactions: yes-green (1)

--- Reply 15 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-04 18:18:59 EST
Message TS: 1796426339.867859
> Yeah I'd like to ramp this up pretty aggressively next week if we can so adding more brands first thing Monday is definitely the way to go
> Reactions: raised_hands::skin-tone-4 (1)

--- Reply 16 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-04 18:19:12 EST
Message TS: 1796426352.259849
> It'd be nice if we could have this totally done before everybody leaves for the holidays

--- Reply 17 of 17 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-12-04 18:29:38 EST
Message TS: 1796426978.713009
> (And with enough time to vet it works without causing stress while off)
