---
name: dynamo-localized-field-reads
description: >
  How to read a translated product or option field (name, description, option name) from the
  Dynamo localization store instead of the CRDB `*ForLocale` accessors. Use when adding or
  reviewing code that reads a localized product field, or when migrating a `getNameForLocale` / `getDescriptionForLocale` /
  `getDataForLocale` call to use Dynamo translations instead.
  Trigger phrases: "localized product name", "localized option name", "DynamoLocalizedFieldFetcher",
  "DynamoLocalizableWireAdapter", "read translations from Dynamo", "getNameForLocale".
paths:
  - core/core-localization/**
  - core/core-cache/**/*DynamoLocalizable*
  - catalogs/catalogs-localization/**
  - backend/backend-localization/**
  - catalogs/catalogs-products/**
  - backend/backend-products/**
  - backend/*/*/src/main/**/DbBackendProduct*.kt
  - catalogs/*/*/src/main/**/DbCatalogProduct*.kt
  - orders/*/*/src/main/**/DbConcreteOrderProduct*.kt
  - backend/backend-persistence/src/main/**/DbBackendProduct*.kt
metadata:
  id: fb975780-e4c9-4c1a-a575-0663c574ec0a
  version: 2
  product_area: LOCALIZATION
content_review_triggers:
  - "\\.getNameForLocale\\("
  - "\\.getDescriptionForLocale\\("
  - "\\.getVariationFieldsByLocale\\("
  - "\\.getDataForLocale\\("
  - "\\.toWire\\(\\w*[aA]dapter\\)"
---

# Reading Dynamo-localized entity fields

| You need                            | Use                                                                                                                 |
| ----------------------------------- | ------------------------------------------------------------------------------------------------------------------- |
| One field across entities           | `DynamoLocalizedFieldFetcher.fetchLocalizedField(s)FromDynamo(entities, DbBackendProduct::name, localeKey)`         |
| Several fields on a product         | `wireAdapter.toWire(product)`; the wire cache routes it through the Dynamo adapter                                  |
| Option display names                | `dynamoLocalizableWireAdapterFactory.create(localeKey).toWire(options)` then `.displayName`                         |
| Product name plus its option names  | `dynamoLocalizableWireAdapterFactory.create(localeKey).toWire(products)`, then `.name` and `.options[].displayName` |
| Always-English product/option names | `EnglishProductNameFetcher` (shared, `backend-products-persistence`)                                                |

**Do not add new calls to `getNameForLocale` / `getDescriptionForLocale` / `getVariationFieldsByLocale`
on product or option entities (`DbBackendProduct*`, `DbCatalogProduct*`, `DbConcreteOrderProduct*`),
or `getDataForLocale` on any `DynamoLocalizable` entity outside its own `localize()`.** They read the
legacy CRDB translations, which are being decommissioned. The only acceptable new use is as the
`?:` fallback immediately after a Dynamo fetch, and those fallbacks will be deleted too. If you
find yourself reaching for one, pick a row from the table above instead. Reviewing a PR that adds
one without a Dynamo fetch in front of it: ask for the fetch.

Likewise never call the entity-side hook `entity.toWire(adapter)` from feature code; always go
through `wireAdapter.toWire(entity)`. The entity hook skips the wire cache, the read gate, and
`localize()`, so it returns CRDB text today and raw column text once CRDB translations are gone.

## Rules

- Name it `fetch*` / `*Fetcher`, never `resolve*`, and name it after everything it returns
  (`fetchLocalizedProductAndOptionNames`, not `fetchLocalizedProductNames` when it also returns option
  names). Inline the fetch or add a private function; a new class is only for reads shared across modules.
- Load entities once, `distinctBy { it.token }`, fetch once above the loop, index per item. Use the
  `List` overload of `toWire`; the single overload does one Dynamo read per entity.
- One Dynamo trip per batch. If a site needs the product name and option names, wire the products
  once and read both off the `Product` protos; do not stack a field fetch on top of `toWire(options)`.
  Wired `options` exclude deleted options, so a deleted option on an old order hits the `?:` fallback.
- One `fetchLocalizedFieldsFromDynamo` call per entity kind: root tokens must share a `TokenType`
  and be distinct or the `check` fails.
- The CRDB accessor appears only as the `?:` fallback, at the call site, never inside a helper, so
  it can be deleted in one line later. Empty Dynamo text is a miss:

  ```kotlin
  val name = localizedProductNames[product.token]?.nullIfEmpty() ?: product.getNameForLocale(localeKey)
  val optionName = localizedOptions[option.token]?.displayName?.ifEmpty { null } ?: option.getNameForLocale(localeKey)
  ```

- Re-apply what the CRDB accessor did: `Descriptions.truncate` for descriptions, trailing defaults
  such as `?: getNameFromVariations()`.
- `orders-migrating` replicated entities (`DbConcreteOrderProduct`, `DbConcreteOrderProductOption`)
  are not `DynamoLocalizable`. Load the `DbBackendProduct` / `DbBackendProductOption` by token first.
- No `Hibernate.unproxy`: metadata resolves from the property reference.
- The injected `WireAdapter` reaches Dynamo only for `Cacheable` entities with an `isDynamoLocalizable`
  cache or `DynamoLocalizableWireable` entities, at the viewer locale. Otherwise inject
  `DynamoLocalizableWireAdapter.Factory` and call `create(localeKey)` on the instance.
- No try/catch; the helpers fail open and log.
- Read the locale and create the adapter outside the transaction; fetch inside the existing read
  session next to the batch loads. Bots will say to move the read out; that was tried and reverted.

## Anti-pattern

Do NOT batch sibling children (variation-map entry values) through `fetchLocalizedFieldsFromDynamo`;
their `rootEntityToken` is the parent's, so they collapse to one key. Wire the parent instead.

## Tests

Component test against the real in-memory table, not a mocked fetcher: add
`TestBackendProductDynamoLocalizationModule` (binds the accessor, turns the PRODUCT gate on) and
`bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()` if options are wired. Seed
CRDB via `serviceEventFixture.createProduct`, Dynamo via `ProductDynamoTranslationSeeder`
(`seedName`, `seedDescription`, `seedVariationValues`); a miss is "don't seed". Use `CRDB_*` and
`DYNAMO_*` constants. Cover: hit, miss, empty text, shared product, mixed batch, gate off via
`ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724`.

## Context

Product translations are moving from CRDB (`DbLocalizedData` / `translated_strings`) to Dynamo. The
per-token read gate is still ramping, so a gate-off token and a degraded Dynamo read look the same:
both return the CRDB value. Once every reader is on Dynamo, CRDB translation writes stop and the
`*ForLocale` accessors and their `?:` fallbacks are removed. Every new direct call to those
accessors is one more site that migration has to find and fix.
