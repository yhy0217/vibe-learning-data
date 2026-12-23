# #eng-shipbob-integration Thread (1794848538.811519)

Channel: #eng-shipbob-integration (C09MLEHLERH)

=== THREAD PARENT MESSAGE ===
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-11-16 12:02:18 EST
Message TS: 1794848538.811519
> Hi all, I’m making a few changes to the Fulfillment side of ShipBob integration right now: <https://app.notion.com/p/faire/ShipBob-retry-flow-design-overview-4072efb5c25a81a4bcf3fc68e93d8905#1e53d761e21c4310b200c9401fd3f974|app.notion.com/p/faire/ShipBob-retry-flow-design-overview…#…>
>
> TL;DR we’re changing how ShipBob boxes become FBF shipments so we stop losing them while billing catches up:
> • `fulfillment_shipments.shipment_token` is now nullable. The webhook saves each box straight away and returns 200, instead of failing until ShipBob billing shows up.
> • A push job creates all of an order’s boxes together once they’re all billed. A sweeper retries every 15 min for up to 15 days.
> • Boxes that can never be created (cancelled, refused, tracking code in use, etc.) get a row in `fulfillment_shipment_push_exclusions` so we stop retrying them.
> • An alert fires if any box goes 24h without being created.
> • This will ship dark behind two switches, we’ll do staging rollout first (which will be fast as obviously there’s barely anything going on there) and then prod.
> Thread: 15 replies (latest: 2026-11-16 13:08:15 EST)

=== THREAD REPLIES (15 of 15 replies) ===

--- Reply 1 of 15 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-11-16 12:02:25 EST
Message TS: 1794848545.212759
> cc: <@U09MBLW7AKS|Rohit Bansal> <@U03N08SLTHC|Chinmaya Nathany>

--- Reply 2 of 15 ---
From: Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
Time: 2026-11-16 12:05:15 EST
Message TS: 1794848715.843109
> Thanks for sharing, QQ: Do we need a different table for push exclusions or can we rely on columns in the existing table?

--- Reply 3 of 15 ---
From: Rohit Bansal <rohit.bansal@faire.com> (U09MBLW7AKS)
Time: 2026-11-16 12:27:54 EST
Message TS: 1794850074.217889
> My understanding is that none of the existing columns can indicate - exclude this shipment/box from the retry. Shipment token being empty means not created yet but a box waiting until billing is ready vs a box that we want to skip looks the same. Is that correct <@U0BJPNWKRDY|Ben Cassell>?
> One alternative is to add a nullable `push_exclusion_reason` column on the current table
> Reactions: heavy_plus_sign (2)

--- Reply 4 of 15 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-11-16 12:29:27 EST
Message TS: 1794850167.260569
> Yes that’s correct.

--- Reply 5 of 15 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-11-16 12:29:55 EST
Message TS: 1794850195.323209
> We can add columns to the existing table instead. That was the original approach I had in the design doc in the first place.

--- Reply 6 of 15 ---
From: Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
Time: 2026-11-16 12:33:19 EST
Message TS: 1794850399.794019
> I'm good with whatever approach Rohit and you prefer, my preference for adding a new table or not depends on how many columns we need and if we feel we'll need more in the future. The original design was a bit hard to parse :)

--- Reply 7 of 15 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-11-16 12:44:00 EST
Message TS: 1794851040.235269
> My guess is that in the future if we’d like to make this more sophisticated the column count will indeed keep growing

--- Reply 8 of 15 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-11-16 12:45:15 EST
Message TS: 1794851115.677519
> Hmm

--- Reply 9 of 15 ---
From: Rohit Bansal <rohit.bansal@faire.com> (U09MBLW7AKS)
Time: 2026-11-16 12:49:54 EST
Message TS: 1794851394.161949
> Since the join table is 1:1 with the box, wondering how much value it adds. What new columns do we need for the exclusion today - is the reason enough? Or we need the excluded at timestamp or any details (error text from SB or backend) for alerting?

--- Reply 10 of 15 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-11-16 12:54:26 EST
Message TS: 1794851666.845269
> Reason is currently sufficient for the exclusion as-written…it’s preferable to add a timestamp on top too

--- Reply 11 of 15 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-11-16 12:54:47 EST
Message TS: 1794851687.963109
> We’d only need more columns to enable more sophisticated attempt / retry patterns (e.g. exponential backoff, counts, etc)

--- Reply 12 of 15 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-11-16 12:55:42 EST
Message TS: 1794851742.546679
> It’s probably better to use an `excluded_at` timestamp for clarity though if we’re going to take that approach

--- Reply 13 of 15 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-11-16 12:56:05 EST
Message TS: 1794851765.463269
> I’d rather not lean on `updated_at` to carry hidden meaning

--- Reply 14 of 15 ---
From: Rohit Bansal <rohit.bansal@faire.com> (U09MBLW7AKS)
Time: 2026-11-16 13:04:26 EST
Message TS: 1794852266.599489
> That makes sense, I’m good with adding a nullable push_exclusion_reason and push_excluded_at columns on fulfillment_shipments.
> Reactions: +1 (1)

--- Reply 15 of 15 ---
From: Ben Cassell <ben.cassell@faire.com> (U0BJPNWKRDY)
Time: 2026-11-16 13:08:15 EST
Message TS: 1794852495.484679
> Alright :aligned: Dropping the new table in favour of just the reason + exclusion timestamp on the original table.
> Reactions: +1 (1)
