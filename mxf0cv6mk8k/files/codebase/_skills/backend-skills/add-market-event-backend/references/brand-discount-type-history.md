# `BrandDiscount.Type` enum — worked examples and numbering rule

This is a _different_ enum from `PromotionalEventType` (step 1) — it lives in
`protos/src/main/proto/faire/promos/promos.proto`, inside
`message BrandDiscount { enum Type { ... } }`, and is shared with dozens of unrelated discount
types (signup bonuses, loyalty credits, first-order incentives, etc.), not just markets.

## Numbering rule

Field numbers are assigned sequentially across the _entire_ enum, interleaved with all the
unrelated discount types — not a market-only sub-sequence. As of this writing the real tail looks
like this (values 71–80, only some of which are markets):

```proto
    /** The discount was matched by Faire during Faire Summer Market 2025. */
    FAIRE_MARKET_JULY_2025 = 71 [deprecated = true];

    /** Discount given to retailers who complete X number of product reviews */
    PRODUCT_REVIEWS_INCENTIVE_V1 = 72;

    /** Discount given to retailers who place their second order with Faire */
    SECOND_ORDER_INCENTIVE_DISCOUNT = 73;

    /** Discount given to retailers who have an open cart for 7 days or more. */
    OPEN_CART_FOLLOWUP_DISCOUNT = 74;

    /** The discount was matched by Faire during Faire Winter Market 2026. */
    FAIRE_MARKET_JANUARY_2026 = 75 [deprecated = true];

    /** Discount given in the opening order for select brands for enrolled Insiders without free shipping **/
    INSIDER_OPENING_ORDER_NON_IFS_DISCOUNT = 76 [deprecated = true];

    /** Discount given to Open with Faire retailers for their first order, granted before their declared store opening month. */
    OPEN_WITH_FAIRE_FIRST_ORDER_INCENTIVE_DISCOUNT = 77;

    /** The discount was matched by Faire during Faire Summer Market 2026. */
    FAIRE_MARKET_JULY_2026 = 78;

    /**
     * Brand-funded free shipping granted because the retailer's order meets the brand's configured
     * free shipping threshold (shipping zone minOrderAmount). ...
     */
    BRAND_FREE_SHIPPING_THRESHOLD = 79;

    /**
     * Brand-funded free shipping granted by a promo code that has no monetary discount component ...
     */
    BRAND_FREE_SHIPPING_PROMO_CODE = 80;
```

Note `FAIRE_MARKET_JULY_2025 = 71` and `FAIRE_MARKET_JANUARY_2026 = 75` — a gap of 4, filled by
unrelated discount types added in between. **Always find the true highest number across the whole
enum** (currently `80`) before assigning the next one — don't assume market entries are numbered
consecutively relative to each other, and don't assume `80` is still the max by the time you read
this; re-check the live file.

## What to copy vs. not

- The doc comment convention (`/** The discount was matched by Faire during Faire <Summer|Winter>
Market <Year>. */`) is specific to market entries — don't copy it onto unrelated additions, and
  don't skip it for a new market entry.
- Only the _market_ values (`FAIRE_MARKET_*`, and historically `FAIRE_SUMMER_MARKET_*` /
  `FAIRE_WINTER_MARKET_*`) follow the "exactly one non-deprecated at a time" pattern. Every other
  value in this enum is unrelated and permanent (or independently deprecated) — don't touch them.
