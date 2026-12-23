# #eng-shipbob-integration Thread (1796313755.126069)

Channel: #eng-shipbob-integration (C09MLEHLERH)

=== THREAD PARENT MESSAGE ===
From: Hanyu Yao <hanyu.yao@faire.com> (U0BSLKBG91A)
Time: 2026-12-03 11:02:35 EST
Message TS: 1796313755.126069
> Hey team! Quick heads-up abt the implementation of <https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c|Product Replication to Shipping>
>
> a PR is up for the 3 CRDB replica table migrations (`products`, `product_options`, `product_option_fulfillment_preferences` )
> <https://github.com/Faire/backend/pull/334339>
>
> These are additive empty tables for now, consumers will come in follow-up PRs behind a default-off feature flag
>
> cc <@U0146NNE8BG|Benjamin Klassen>  added you as a reviewer as well for shipping-side sign-off. Please lmk if anyone has any concerns or feedback on the table structure / design
> Thread: 2 replies (latest: 2026-12-03 13:35:47 EST)

=== THREAD REPLIES (2 of 2 replies) ===

--- Reply 1 of 2 ---
From: Chinmaya Nathany <chinmaya.nathany@faire.com> (U03N08SLTHC)
Time: 2026-12-03 11:37:27 EST
Message TS: 1796315847.349949
> Thanks, wonder if we need a shipping review given we’re aligned on the Design Doc, might save them some reviews & time :)
> Reactions: nod-yes (1)

--- Reply 2 of 2 ---
From: Benjamin Klassen <ben.klassen@faire.com> (U0146NNE8BG)
Time: 2026-12-03 13:35:47 EST
Message TS: 1796322947.990979
> I’m aligned with you moving forward based on the proposed design without needing approval from the shipping service side on each PR
>
> If you’re updating things related to shipping flows, though, I’d advise getting a review from <#C046PTRLBPG|pod-shipping> of course
> Reactions: raised_hands (1)
