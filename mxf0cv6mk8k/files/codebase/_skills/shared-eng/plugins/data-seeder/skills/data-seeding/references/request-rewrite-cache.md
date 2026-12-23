# Request rewrite cache

Glance. Match by intent, not string matching: **Match** phrases are examples of how users ask. Apply a case only when the request actually wants that outcome. If it's negated, about a **Skip** surface, or you're unsure, it's a miss and nothing changes. On a hit, copy **Set** onto templates (same values; use the current capabilities-schema property name if it differs).

Add a case: `Match` / `Set` / `Avoid`. One sentence besides the JSON.

---

## PDP `visuals.show_vertical_image`

Match: `vertical image`, `vertical images`, `PDP vertical`, `visuals.show_vertical_image`. Skip shop-preferences, tiles, brand page, `should_show_vertical_image`.

Set:

```json
{
  "taxonomyType": "Dress - Women's",
  "images": [{ "width": 900, "height": 1200 }]
}
```

Avoid: shop-preferences `should_show_vertical_image` (tiles, not PDP); accessories/jewelry/bags; GET `/api/v2/product` before `category_tree_node_products.category_group=APPAREL` exists (24h Redis false).

## Faire Source multi-brand (batched) order

Match: `Faire Source multi-brand order`, `batched order view`, `order number tooltip`, `orderNumberTooltip`, `is_faire_source_multi_brand`, `faire_source_brand_order_group`. Skip single-brand Faire Source orders.

Set on the order (2+ brands, all `ENROLLED_WITH_BENEFITS_US`), and put the retailer in bucket `overrideAsTrue` for `FAIRE_SOURCE_BATCHED_ORDER_VIEW_ENABLED_270526` (`userSettingOverrides` or `POST /api/setting/override`):

```json
{ "brandTokens": ["$FS_BRAND_A", "$FS_BRAND_B"], "checkoutTogether": true }
```

Avoid: bucket names `true`/`enabled`/`on`/`treatment` (400 `Invalid segment or bucket name`, means wrong bucket, not unavailable); omitting `checkoutTogether` (one order per brand); any non-Faire-Source brand in the order (flag stays false). Verify `list-by-brand-order-groups` returns `faire_source_brand_order_group`.

## Faire Source (single-brand) order

Match: `Faire Source order`, `Faire Source order details`, retailer `with Faire Source access`, `Fulfilled by Faire order`. Skip multi-brand/batched Faire Source orders and Faire Source carts that are never placed.

Set on the retailer (or `POST /api/setting/override` after creation):

```json
{
  "userSettingOverrides": [
    {
      "settingName": "FULFILLED_BY_FAIRE_RETAILER_EXPERIENCE_250710",
      "bucket": "overrideAsTrue"
    }
  ]
}
```

Set on the order (one brand enrolled `ENROLLED_WITH_BENEFITS_US`; 2+ of its products):

```json
{
  "brandTokens": ["$FS_BRAND"],
  "productTokens": ["$FS_PRODUCT_A", "$FS_PRODUCT_B"]
}
```

Avoid: relying on the default New York retailer without the override (the setting is only partly rolled out there; on prerelease the order silently came back non-Faire-Source); non-`ENROLLED_WITH_BENEFITS_US` brands; filing a capability gap (no checkout input marks an order Faire Source; the backend decides). A retailer in a Faire Source US state such as Texas, where the setting is fully on, also works.

## Checkout overdue / unpaid Insider notice

Match: `overdue Insider`, `unpaid Insider`, `Insider membership overdue`, unpaid Insider notice on Checkout, payment methods list from Checkout origin after a failed Insider charge. Skip active/paused/cancelled Insider, Faire Pay or invoice overdue without Insider, and first-time retailers that must stay new users.

Set a completed prior order on the retailer (Checkout hides the unpaid Insider notice when the account has zero orders, even if membership is overdue and a cart exists); keep unpaid/overdue Insider still offered for enrollment and at least two payment methods:

```json
{ "numOrders": 1, "orderState": "DELIVERED" }
```

Avoid: cart-only seeds with no order history (new-user Checkout omits the notice); `ACTIVE` Insider; treating Faire Pay overdue invoices as Insider unpaid.

## Excluded-from-total order summary row (cross-border duties/VAT/fees)

Match: `excluded from total`, `EXCLUDED_FROM_TOTAL`, `line_item_placement`, `FEES_EXCLUDED_FROM_TOTAL`, amount `outside the order total`, `billed separately`, `Est. duties, VAT and fees`, order-total breakdown below-total rows. Skip in-total tax/shipping rows and Insider/membership savings rows.

No template field sets placement (the backend decides it), so don't file a capability gap. Prerelease returned `Est. duties, VAT and fees | £51.00 | EXCLUDED_FROM_TOTAL` for this seed.

Set on the retailer (the overrides are required; if the template can't take `userSettingOverrides`, apply them with `POST /api/setting/override` after creation):

```json
{
  "user": { "locale_key": { "country": "GBR", "language": "ENG" } },
  "info": { "country": "GBR" },
  "verified": true,
  "userSettingOverrides": [
    { "settingName": "ENABLE_COMBINED_DTFS_UX_260727", "bucket": "testing" },
    {
      "settingName": "ENABLE_BROKERAGE_FEE_ESTIMATION_251009",
      "bucket": "testing"
    }
  ]
}
```

Set on the order (US brands, the default brand country; put their products in the retailer's cart or order):

```json
{
  "brandTokens": ["$US_BRAND"],
  "productTokens": ["$US_PRODUCT_A", "$US_PRODUCT_B"]
}
```

Avoid: same-country (US→US) or EU-brand orders (no cross-border duties); omitting the overrides (the row only appears for some carts); filing a gap for a missing `EXCLUDED_FROM_TOTAL` input. The row is verified on the cart summary only, so check `line_item_placement` on a placed order before relying on it there. If `testing` returns 400 for the brokerage setting, look up that setting's valid buckets; don't treat it as unavailable.

## Order summary duties / import-VAT disclaimer

Match: `duties disclaimer`, `import VAT disclaimer`, `dutiesDisclaimer`, `duties_disclaimer`, order summary/total sheet with a duties note. Skip excluded-from-total fee rows (see above).

No field sets it: the backend adds `duties_disclaimer` when the brand's country differs from the retailer's, so don't file a capability gap. Verified on new_staging with a US brand, UK retailer, `NEW` order.

Set on the retailer, and order 2+ products from a US brand (the default brand country):

```json
{
  "user": { "locale_key": { "country": "GBR", "language": "ENG" } },
  "info": { "country": "GBR" },
  "verified": true
}
```

Avoid: same-country brand and retailer (no disclaimer).

## Faire Source shop snap header / About page

Match: `Faire Source snap header`, `shop header and about page experience`, information action in the Faire Source shop page top bar, shop-page variant of the Faire Source marketing modal. Skip the Faire Source multi-brand order case and brand-side shop pages.

Set on the retailer (both parts are required; if the template can't take `userSettingOverrides`, apply the override with `POST /api/setting/override` after creation):

```json
{
  "insiderInfo": { "membershipState": "ACTIVE" },
  "userSettingOverrides": [
    {
      "settingName": "ENABLE_FAIRE_SOURCE_SNAP_HEADER_WITH_ABOUT_PAGE_260420",
      "bucket": "treatment"
    }
  ]
}
```

Avoid: adding a template field or filing a capability gap for this (the setting override is the whole recipe); non-`ACTIVE` Insider (the backend only reads this experiment for active Insiders, so the header stays off). Verify the shop header response returns `is_enabled: true` for the retailer. If the override fails because the setting no longer exists, the experiment has been cleaned up: drop the override, check whether the header is now on by default, and flag this case as stale.

## Faire Market list (Account banner, Market List screen, On my list buttons)

Match: `Market List`, `Faire Market list`, `My Market List`, `On my list`, `add to market list`, the Account/Profile tab market list banner, the market list button on brand tiles or the brand page during a Faire Market. Skip brand-side market promotions and the showtime homepage takeover.

Two gates must both be on. `marketEventOverride` (`ACTIVE_MARKET_XP_OVERRIDE`) puts the event in a phase where `retailer_features.is_market_list_enabled` is true. `ENABLE_MARKET_LIST_BUTTON_260914` is the kill switch: Android and iOS check it before showing the Account banner, and the backend hides the tile button and brand-page banner when it is off. On prerelease it is off for Android and iOS (on for web), so mobile runs need the override; the bucket name is literally `override true`, with a space. On new_staging it is on for everyone and has no test bucket, so skip the override there.

Set on the retailer, and apply the override before the app signs in:

```json
{
  "marketEventOverride": "MARKET_LIST",
  "marketListBrandTokens": ["$BRAND_A", "$BRAND_B"],
  "userSettingOverrides": [
    {
      "settingName": "ENABLE_MARKET_LIST_BUTTON_260914",
      "bucket": "override true"
    }
  ]
}
```

Avoid: seeding only `marketEventOverride` for an Android or iOS run on prerelease (the banner never shows); bucket names `true`/`overrideAsTrue`/`treatment` (400); `BRAND_PORTAL` or `AFTER_SHOW` presets (no market list in those phases; any preset from `MARKET_LIST` through showtime works); blaming the `overrideMarketExperience` warning `Failed to generate homepage layout ... Requested path was not found` (the seeder still calls `/api/layout/generate-page-layout`, which moved to `/api/v3/`; it only affects the precomputed homepage, not the market list); reading the list back with `GET /api/v2/retailers/{retailer}/boards/event` on a read-only session (get-or-create, 403). Verify the setting allocation returns `override true` for the retailer.
