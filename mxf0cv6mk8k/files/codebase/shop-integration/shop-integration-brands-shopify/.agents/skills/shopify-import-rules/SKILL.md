---
name: shopify-import-rules
description: Behavior guide for Shopify import rules and the default minimum order quantity, which set Faire product fields (minimum order quantity and case pack size) when shop-integration creates a product. Use when changing ImportRuleEvaluator, the import rules endpoints or save validator, pos_brand_import_rules, the MOQ import or default MOQ toggles, the brand link or catalog import default MOQ, or the create-product conversion in ShopifyToFaireProductConverter; also when adding a new rule field or a new condition type.
metadata:
  product_area: BRAND_SHOPIFY_PREFERENCES
  spec_kind: feature-guide
paths:
  - "shop-integration/shop-integration-brands-shopify/src/**/com/faire/shop_integration/faire/brand/catalog/import_rules/**"
  - "shop-integration/shop-integration-brands-shopify/src/**/com/faire/shop_integration/converters/ShopifyToFaireProductConverter*"
  - "shop-integration/shop-integration-brands-shopify/src/**/com/faire/shop_integration/backfill/*ImportRule*"
  - "shop-integration/shop-integration-brands-shopify/src/**/com/faire/shop_integration/backfill/DefaultMinOrderQuantityBackfill*"
  - "shop-integration/shop-integration-brands-shopify/src/**/com/faire/shop_integration/link/brand/BrandLinkSettingsCRUDService*"
  - "protos/src/main/proto/faire/shop_integration/brand_import_rules.proto"
---

# Shopify import rules

## Feature Summary

A brand keeps an ordered list of rules for each supported Faire product field. A rule says "when the Shopify
product matches this condition, set the field to this value". When shop-integration creates a Faire product from
a Shopify product, it resolves the rules once and writes the results into the create request. There are two fields,
minimum order quantity (MOQ) and case pack size, and the only conditions are DEFAULT and a Shopify product TAG.

## Scope and boundaries

- In scope: storing and validating rules (`GetImportRulesAction`, `SaveImportRulesAction`,
  `ImportRulesService`, `ImportRulesSaveValidator`), and applying them on product creation.
- Rules apply only on **create**. Content sync, price sync and inventory sync never read them, and an existing
  Faire product never changes when a rule changes.
- Case pack size is the only field that changes case size. When a case pack rule matches, its value replaces the case
  size the caller passes in, and becomes the product's `unitMultiplier`. Flows that run after create read
  `unitMultiplier` through `ShopifyProductCaseSizeResolver`, so they follow the rule without reading rules.
- The DEFAULT case pack rule is independent of `brand_links.default_case_size`. The rules endpoints never read or
  write the brand link default; only `ImportRulesService.createMissingDefaults` copies it once, into a new DEFAULT
  row. An empty DEFAULT means "use the case size the caller passes in".
- Known gap: the price sync preview for Shopify products not yet on Faire
  (`AllProductOptionPriceSyncPreviewFetcher`) has no Faire `unitMultiplier`, so it still uses the brand link default.
- The Shopify app owns the rules editor UI.

## Terminology

- **Field**: the Faire product attribute a rule set controls (`ImportRuleField`).
- **Condition type**: how a rule matches a product (`ImportRuleConditionType`).
- **Position**: a rule's index in its field. Position 0 is always the DEFAULT rule; matching rules sit at 1..n.
- **Field value**: the rule's stored string, parsed per field. For MOQ it is a whole number of **units**, used
  as-is and never multiplied by case size. For case pack size it is a whole number of units per case from 1 to
  1,000,000. The default's value may be empty.

## Key behaviours and flows

1. Every Shopify create path calls `ShopifyToFaireProductConverter.toFaireCreateInternalProduct`: catalog import,
   the new-product job, and the admin diagnostics dry run. Callers never load rules themselves.
2. The converter applies rules only when the POS link has an active brand link and
   `ENABLE_BRAND_SHOPIFY_MOQ_IMPORT_261109` is on for the brand token. Otherwise, or when the brand has no
   active rules, the create request is exactly what it was without the feature.
3. The converter calls `ImportRulesService.resolveActive`. It loads all active rules for the brand link (one
   indexed query) and groups them by field. While loading, it turns each row into an `ActiveImportRule` whose
   condition is already normalized (`ImportRuleConditionKey`), so evaluation never re-normalizes rule values.
   It passes those rules and the product's tags to `ImportRuleEvaluator.resolve`.
   The result is `ResolvedImportRules`, with one nullable property per field. Null means no rule produced a
   value, and the converter keeps its own value.
4. Within a field, rules are checked from the highest position down and the first match wins. A TAG rule
   matches when its value equals one of the product's `PRODUCT_TAG` tags, compared trimmed and
   case-insensitively. With no match, the DEFAULT rule's value applies.
5. Case pack resolves first. The effective case size is the resolved case pack, or the caller's case size (for a
   catalog import, its `default_case_size`) when no case pack rule produced a value. The converter uses it for
   `unitMultiplier`, starting inventory, MOQ rounding and option prices: create-time prices go through
   `ShopifyProductCaseSizeResolver` with the effective case size, so CASE and MIXED brands divide by it and UNIT
   brands keep a divisor of 1. Later price syncs divide by the product's stored `unitMultiplier` and never read
   rules, and nothing re-prices a product after create, so create-time prices must already use it. With no case
   size at all, the resolver falls back to the brand link default.
6. The converter sets MOQ to the resolved value, rounded up to a multiple of the effective case size, because
   Catalogs rejects a published product whose MOQ is not a multiple of `unitMultiplier`. With no match and an
   empty or missing default, MOQ is the effective case size, unless the default MOQ toggle below is on: then the
   catalog import's or brand link's default MOQ fills in, rounded the same way. See
   [references/default-min-order-quantity.md](references/default-min-order-quantity.md).

The evaluator never throws on stored data. A rule with an unparseable value or a missing condition value is
skipped, and a bad default is treated as empty.

## Data and state

- `pos_brand_import_rules` (`DbPosBrandImportRule`) is the only source of truth. Saves soft-delete
  (`deleted = true`) and revive rows rather than hard-deleting.
- Field and condition type are stored as enum names in varchar columns, so adding an enum value needs no
  migration.
- `condition_value` uses a case-insensitive collation and is part of a unique key with brand link, condition
  type and field. Two rules whose values differ only in case or surrounding whitespace cannot coexist.
  DEFAULT rows have a NULL `condition_value`, so the key cannot stop duplicate DEFAULTs; code that creates them
  must check for a live DEFAULT first.
- Links created with `ENABLE_BRAND_SHOPIFY_IMPORT_RULE_DEFAULTS_261116` on, or run through
  `CreateImportRuleDefaultsS3Backfill`, start with an MOQ DEFAULT of 1 and a case pack DEFAULT equal to the link's
  `default_case_size`. `ImportRulesService.createMissingDefaults` writes them and never overwrites an existing
  DEFAULT. Other links keep the empty-default behaviour, and GET fills one in. An MOQ of 1 matches the empty default,
  because the converter rounds it up to one case.

## Settings, flags, and overrides

- `ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_MOQ_IMPORT_261109` (brand token, default `false`, test default
  `true`) gates both fields: applying rules on import and showing the editor in the Shopify app. One toggle covers
  MOQ and case pack size.
- In tests, turn it off with `settingsMutator.writeSingleValue(ENABLE_BRAND_SHOPIFY_MOQ_IMPORT_261109, false)`.
- `ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_IMPORT_RULE_DEFAULTS_261116` (brand token, default `false`, test
  default `false`) makes `BrandLinkManager` create the DEFAULT rows when it creates a new brand link. It does not run
  on relink. The rows only change imports when the MOQ toggle above is also on.

- `ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116` (brand token, default `false`, test default
  `true`) makes product create use the default MOQ when no MOQ rule resolves, and shows the field in the Shopify
  app. While it is off, every settings save sets the link's default MOQ to its case size; while it is on, a saved
  MOQ must be a multiple of the case size.

## Backfills

Both read a CSV from the temp engineering bucket (`csvFileName` parameter), allow a header line starting with
`brand_token`, ignore every toggle, write nothing in a dry run, and count rows by outcome in
`ImportRulesBackfillRowMetric`. Skipped rows log a warning.

- `CreateImportRuleDefaultsS3Backfill`: one brand token per line. Calls `createMissingDefaults` on the brand's active
  link; a brand with no active link is skipped. Re-running is a no-op.
- `UpsertImportRulesS3Backfill`: one rule per line, with columns
  `brand_token,field,condition_type,condition_value,field_value,position,rule_token`. `condition_value` and
  `rule_token` may be empty. `ImportRuleUpserter` checks each row with the same per-rule checks as save
  (`ImportRulesSaveValidator.validateRuleValues`) and stores the canonical value. Then, on the brand's active link:
  - With a `rule_token`, it updates the position, tag and value of that rule. A token that is missing, soft
    deleted, on another link, or of another field or condition type is skipped; it never revives a deleted rule.
  - Without one, a live rule with the same condition (DEFAULT, or the same normalized tag) is skipped. A
    soft-deleted TAG row with the same tag is revived, because it still holds the unique key. Otherwise it inserts
    a rule, unless the field already has 10 live rules.
  - A row whose position another live rule of the field holds is skipped.

## How to test

- Evaluator logic: unit tests in `ImportRuleEvaluatorTest` (pure, no DI).
- Conversion: `ShopifyToFaireProductConverterTest` seeds a pos product with tags and stores rules with
  `DbPosBrandImportRule.Factory`, then asserts on the `CreateInternalProduct`.
- End to end: `CreateFaireBrandProductJobHandlerComponentTest` runs the new-product job and asserts on
  `FakeBrandFaireInternalClient.getProductCreationRequests()`.

## Extending

- Adding a field the rules can set: [references/adding-a-field.md](references/adding-a-field.md).
- Adding a condition other than tags: [references/adding-a-condition.md](references/adding-a-condition.md).
