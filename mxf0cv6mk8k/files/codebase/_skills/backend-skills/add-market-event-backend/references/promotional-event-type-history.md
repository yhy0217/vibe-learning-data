# `PromotionalEventType` enum — worked examples

This shows the real tail of `protos/src/main/proto/indigofair/promotional_events.proto`
as of the July 2026 cycle. It's here to make the pattern unambiguous across multiple real
transitions — always confirm against the live file before editing; this file will have moved on.

```proto
  FAIRE_MARKET_JULY_2025 = 14 [
    deprecated = true,
    (eventGroup) = MARKET,
    (eventWithDiscountMatchType) = "FAIRE_MARKET_JULY_2025",
    (eventDefaultPromoCode) = "FAIREMARKET_JUL25"
  ];
  FAIRE_MARKET_JANUARY_2026 = 15 [
    deprecated = true,
    (eventGroup) = MARKET,
    (eventWithDiscountMatchType) = "FAIRE_MARKET_JANUARY_2026",
    (eventDefaultPromoCode) = "FaireMarket_Jan26"
  ];
  FAIRE_MARKET_JULY_2026 = 16 [
    (eventGroup) = MARKET,
    (eventIsFeaturedEvent) = true,
    (eventWithDiscountMatchType) = "FAIRE_MARKET_JULY_2026",
    (eventDefaultPromoCode) = "FAIREMARKET_JUL26"
  ];
```

## What stays constant across every cycle

- `(eventGroup) = MARKET` — never changes for a Faire Market entry.
- `(eventWithDiscountMatchType)` — always equals the enum name itself, as a string.
- Exactly one value has `(eventIsFeaturedEvent) = true` — the current/upcoming market. The
  moment a new value is added with this flag, the previously-featured value loses the flag and
  gains `deprecated = true`.

## What varies, and don't over-fit to one example

- `(eventDefaultPromoCode)` casing is **not** perfectly consistent historically — compare
  `"FAIREMARKET_JUL25"` (all caps) to `"FaireMarket_Jan26"` (mixed case) above. Don't invent a
  "correct" casing rule from a single example; match whatever the caller supplies as `promoCode`,
  and if they didn't specify one, match the most recent cycle's convention rather than picking
  a new one.
- The numeric ID is always `highest existing + 1` — verify the actual highest value in the live
  file rather than assuming this document's `16` is still current.
