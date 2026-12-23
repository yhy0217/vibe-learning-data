---
name: generate-data-seeding-templates
description: >
  Generate standalone JSON template files for brands, retailers, and products. Called by
  `data-seeding`. For end-to-end seeding use `data-seeding`; for assembling `data_template.json`
  use `build-data-template`. Ensures tokenAlias uniqueness (see data-seeding/references/token-alias.md),
  uses realistic names, and discovers schema from faire CLI.
user-invocable: false
metadata:
  id: adfc862f-e72e-41dd-b2be-142b57eee7c2
  version: 11
  product_area: e2e_infrastructure
---

# Generate Data Seeding Templates Skill

## Role

Generate JSON template files for data seeding. Base all templates on the S3 capabilities JSON (`templateSchemas`) — do not invent schemas. Return file paths to the calling skill.

## Repository Awareness

This skill can run in two modes:

- **Repo-backed mode:** Enter this when the caller passes a non-empty `checkout_path` and
  `test -d "$checkout_path/data"` succeeds. Write templates under `$checkout_path/data/`.
- **Draft mode:** If `checkout_path` is absent or that check fails, write templates under
  `./tmp/data-seeder/` and report that they are not executed, committed, or ready for PR until
  copied into a data-seeder checkout.

When checking `tokenAlias` uniqueness in draft mode, run `grep -r '"tokenAlias"' <checkout-path>/data/` if a checkout path is provided. If no checkout is available, warn that uniqueness is provisional and must be rechecked before persistence.

## Where Each Entity Goes

**Template files** (create physical JSON files under `templates/`):

- Brands → `templates/brand/brand_[tokenAlias].json`
- Retailers → `templates/retailer/retailer_[N].json` (1-based in this batch)
- Products → `templates/product/product_[N].json` (1-based in this batch)

**Inline in `data_template.json`** (no separate files):

- Orders → define in the `orders` array
- Conversations → define in the `conversations` array

For non-core entities (reviews, collections, etc.), use the capabilities cache to determine
whether they go in the data template or require a standalone `faire create` command. Do not
hard-code their schemas.

## Generation Steps

### 1. Load templates from the shared S3 cache

Before creating anything, use the workflow-level capabilities cache populated by `discover-faire-data-capabilities`:

```bash
CAPABILITIES_FILE="${CAPABILITIES_FILE:-${FAIRE_CLI_CAPABILITIES:-/tmp/faire-cli/faire-cli-capabilities.json}}"
```

Do not run additional `aws s3 cp` commands from this skill. If that file is missing, return
`ERROR: Capabilities cache missing at <resolved path>. The calling skill (data-seeding) must invoke discover-faire-data-capabilities before retrying.` Do not call
`discover-faire-data-capabilities` from here.

If the cache exists but schemas are unusable, return:

```text
ERROR: Cannot fetch template schemas. Run `faire sso` to authenticate or check network connectivity.
```

Do not proceed without the schema. Extract the relevant template schemas from `templateSchemas.brandTemplate`, `templateSchemas.retailerTemplate`, and `templateSchemas.productTemplate`. Change the fields listed below, plus any extra caller-specified properties that exist on those schemas.

### 2. Check tokenAlias uniqueness and validate format

Read `../data-seeding/references/token-alias.md` in full and apply it before writing any brand
template. Use `"[data-seeding skill folder]/scripts/sanitize-token-alias.sh"`. If the
script is missing, sanitize inline: (1) lowercase, (2) remove characters not in `[a-z0-9]`,
(3) if fewer than 2 characters remain, stop and report the original value — do not invent a
pad, (4) truncate to 50. On collision, append `2`, `3`, … then shorten the base so the full
alias still matches `^[a-z0-9]{2,50}$`.
`artisancandles` → `artisancandles2` → `artisancandles3`. Stop at the first unused value.

### 3. Create brand templates

Fields to set:

- `forceNewEntity`: `true` (always)
- `tokenAlias`: unique value from `../data-seeding/references/token-alias.md`
- `info.brand_name`: a descriptive business name — e.g. `"Artisan Candles Co"`, `"Blue Ridge Pottery"`, `"Jade & Ember Jewelry"`. Not `"Test Brand"`, `"Brand 1"`, or `"My Company"`.
- `info.contact_name`: the contact person's full name (distinct from the brand name) — e.g. `"Maria Garcia"`, `"James Okafor"`. Not `"Test User"` or `"Admin"`.
- `user.first_name`, `user.last_name`: the contact person's name (same person as `contact_name`)
- `user.email_address`: a test email
- `user.locale_key`: `{"country": "USA", "language": "ENG"}` or as requested
- `info.based_in_country`, `info.based_in_state`, and monetary currencies: keep these aligned with `user.locale_key.country` and the brand's `shopCurrency`
- `shopCurrency`: set it to the currency supported by the brand country when the template exposes it; common mappings are USA→USD, CAN→CAD, GBR→GBP, AUS→AUD, and EU countries→EUR
- `createProductsForAllCategories`: omit or set `false` — it creates 100+ products and is very slow

### 4. Create retailer templates

Fields to set:

- `forceNewEntity`: `true` (always)
- `info.matched_business.name`: a descriptive store name — e.g. `"The Corner Boutique"`, `"Main Street Market"`, `"Coastal Home Goods"`. Must not contain `"Faire"` (API returns 400). Not `"Test Store"`, `"Retailer 1"`, or `"My Shop"`.
- `user.first_name`, `user.last_name`: the owner's full name (distinct from the store name) — e.g. `"John Smith"`, `"Priya Nair"`. Not `"Test User"` or `"Admin"`.
- `user.locale_key`: country/language as requested
- `info.country`: country code
- `paymentTerm`: `"NET60"` (US default), `"NET30"`, `"SEPA"`, or `"PAYMENT_ON_SHIPMENT"`
- `netTermsAmount`: credit limit for NET30/NET60 (e.g. `3500`)
- `SEPACapAmount`: credit limit for SEPA (e.g. `800000`)

Optional when requested: `insiderInfo`, `owfInfo`, `numAdditionalUsers`, `subUserInfo`,
`numAdditionalLocations`, `faireCreditAmount`.

See `references/retailer-examples.md` for US NET60, French SEPA, Canadian insider, and other
configurations. Store names must not contain `"Faire"`.

### 5. Create product templates

Infer product category from the brand name (candles, ceramics, jewelry, or home goods; default
home goods). Caller-specified product fields that exist on `productTemplate` must be written and
win over brand-name inference. Generate 5 products by default. Use 3 only when the caller asks for a minimal
set. Use up to 10 only when the caller asks for a large catalog. Use realistic names,
1–2 sentence descriptions, `"productState": "PUBLISHED"`,
`"orderability": "IMMEDIATE"`, required `minOrderQuantity` and `unitMultiplier`, and prices in
cents (`12000` = $120.00). Each product is a separate JSON file. See `references/product-examples.md`.

Resolve the parent brand's country/currency before choosing prices. `wholesalePrice` and `retailPrice` are interpreted in the brand's shop currency during product creation; the product template usually has no explicit currency field. If a copied or generated brand is CAN/CAD, do not assume USD product creation. If the request requires USD products or domestic US orders, update the parent brand template to USA/USD consistently (`user.locale_key.country`, `info.based_in_country`, minimum amount currencies, and `shopCurrency`) before nesting products under it.

Do not paper over a country/currency mismatch by adding unsupported currency fields to the product template. Product creation will reject mismatches such as a Canadian brand with USD pricing (`currency USD is not supported for country CAN`), so fix the brand/pricing context before execution.

Do not set blank brand-token fields in product templates. If the product schema contains `brandToken`, `brand_token`, or a similar field and the value would be empty, omit the field entirely; `faire create data` injects the brand context from the parent brand entry.

### 6. Inline entities (orders, conversations)

Do not write these as standalone template files. Pass them to `build-data-template` as
`data_template.json` arrays. Label/reference rules live in `build-data-template`.

## data_template.json

Do not assemble `data_template.json` here. Return template paths to `data-seeding`, which calls
`build-data-template`. Do not add `"version": 2` to individual brand, retailer, or product files
— that belongs on the assembled `data_template.json`.

See `references/brand-examples.md`, `references/retailer-examples.md`, and
`references/product-examples.md` for worked examples.

## Error handling

| Failure                                                               | Action                                                                                                                                                                                                    |
| --------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Cache file missing                                                    | Return `ERROR: Capabilities cache missing at <resolved CAPABILITIES_FILE or FAIRE_CLI_CAPABILITIES path>. The calling skill (data-seeding) must invoke discover-faire-data-capabilities before retrying.` |
| Cache present but `templateSchemas` is null or unusable               | Return `ERROR: Cannot fetch template schemas. Run faire sso to authenticate or check network connectivity.`                                                                                               |
| Template JSON is invalid (syntax error, missing required field)       | Throw `ERROR: Generated template at [path] failed validation: [reason]. Fix and retry.`                                                                                                                   |
| File write fails (permission denied, path not found)                  | Throw `ERROR: Could not write [path]: [OS error]. Ensure the directory exists and is writable.`                                                                                                           |
| `tokenAlias` collision found after grep                               | Append `2`, then `3`, … and shorten the base so the result still matches `^[a-z0-9]{2,50}$`.                                                                                                              |
| `tokenAlias` violates `^[a-z0-9]{2,50}$` (uppercase, `_`, `-`, space) | Follow `../data-seeding/references/token-alias.md`. Do not invoke `faire create brand` with an invalid alias.                                                                                             |

## Return value

```json
{
  "templates": {
    "brands": [
      {
        "path": "templates/brand/brand_artisancandles.json",
        "tokenAlias": "artisancandles"
      }
    ],
    "retailers": [
      {
        "path": "templates/retailer/retailer_1.json",
        "storeName": "The Corner Boutique"
      }
    ],
    "products": [{ "path": "templates/product/product_1.json" }]
  }
}
```
