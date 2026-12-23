# Area C — Price sync

Companion playbook to [../SKILL.md](../SKILL.md); see [../reference.md](../reference.md) for the
full table/column catalog, entity↔table↔file mapping, and query cookbooks. All paths are relative to
repo root.

What governs it: `pushPrices` (+ `pushPricesEnabledAt`), `ongoingPriceSyncBehavior`
(`PRESERVE_MARGIN_SYNCING` vs `SOT_ONLY_SYNCING`), `price_conversion_settings`
(retail/wholesale percentages), `shopifySellingMethod`. Key tables: `pos_product_option_prices`,
`pos_product_options.price_amount` (deprecated), `ANALYTICS.CATALOGS.PRODUCT_OPTION_PRICES`
(`WHOLESALE_PRICE_CENTS`/`RETAIL_PRICE_CENTS`/`CURRENCY`). Key code:
`faire/brand/sync/price/FaireBrandPricePusherJob`, `FaireBrandPushAllPricesJobHandler`,
`syncpos/events/PosProductOptionPriceChangedEventJob(Handler)`.

Common root causes / hypotheses:

- Price not pushed to Shopify: `pushPrices` off, or enabled after the last price change (no re-push).
- Wrong price: conversion percentage in `price_conversion_settings`, or case normalization, or
  multi-currency — confirm which `CURRENCY`/`PRICE_REGION` row you're comparing.
