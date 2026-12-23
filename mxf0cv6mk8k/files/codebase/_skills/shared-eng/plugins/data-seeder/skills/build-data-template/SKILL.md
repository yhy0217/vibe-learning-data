---
name: build-data-template
description: >
  Build and validate a data_template.json consumed by `faire create data`. Called by
  `data-seeding` after `generate-data-seeding-templates` or `copy-entity`. Handles brands,
  retailers, products, catalogs, orders, returnOrders, flashSales, and conversations.
user-invocable: false
metadata:
  id: 48f738d9-0c98-454c-92f4-27ed52d564d0
  version: 10
  product_area: e2e_infrastructure
---

# Build Data Template Skill

Assemble a valid `data_template.json` from a set of entity template paths and optional inclusions.

---

## Capabilities JSON

Before writing the template, load the workflow-level capabilities cache:

```bash
CAPABILITIES_FILE="${FAIRE_CLI_CAPABILITIES:-/tmp/faire-cli/faire-cli-capabilities.json}"
```

Use `templateSchemas.dataTemplate` from that file as the authoritative schema for allowed fields,
types, and enum values in the template. Do not invent field names or structures — use what the
capabilities say. If the file is missing, call `discover-faire-data-capabilities` once to fetch it.
If that also fails, stop and return the error from `discover-faire-data-capabilities` verbatim,
prefixed with `build-data-template: capabilities unavailable —`. Do not guess field names.

---

## Value placeholder rules

Entity references (`$BRAND`, `$PRODUCT-1`) are resolved by `faire create data`
from labels in this template - leave them alone. Value placeholders
(`$DATE_30_DAYS_PAST`, `$EMAIL`, ...) are template vocabulary that nothing
downstream expands, so whatever is written here is what reaches the API.

The catalog is the **Random value placeholders** list in `faire-cli`'s create
README (`packages/internal-tools/faire-cli/src/commands/create/README.md` in
`Faire/frontend`). Read it rather than assuming a placeholder exists.

Resolve every `$DATE_*` placeholder before writing the file, recursively, at
whatever depth it appears - including inside arrays such as
`orders[].overrides.shippingGroups[]`. Write epoch milliseconds as JSON
numbers, against one clock reading per template. A `$DATE_*` name outside the
catalog resolves the same way, to the date the name describes; what must never
survive is the string. Leave the other value placeholders untouched.

A placeholder that is not in the catalog is a template defect to repair while
you assemble the template, not a reason to stop. Replace it there with the
catalog placeholder or the literal value the template meant, so the finished
template handed to the validation checklist already holds valid values and no
check fails over it. Repair first and keep going; the checklist below stays the
backstop for anything that somehow survives, and a date field typed `number`
holding a string is why it matters - that is rejected only after earlier
entities exist, leaving a partial write.

---

## Label and reference rules

Reference format must match label format exactly:

| Entity          | Label                      | Reference                    |
| --------------- | -------------------------- | ---------------------------- |
| Single brand    | `"BRAND"`                  | `"$BRAND"`                   |
| Single retailer | `"RETAILER"`               | `"$RETAILER"`                |
| Single product  | `"PRODUCT"`                | `"$PRODUCT"`                 |
| Multiple brands | `"BRAND_US"`, `"BRAND_EU"` | `"$BRAND_US"`, `"$BRAND_EU"` |

For a single entity, references use the label exactly. With `numberToCreate` greater than one,
V2 expands labels with hyphen suffixes (`PRODUCT-1`, `PRODUCT-2`), not underscore suffixes.

---

## Structure

Every V2 entity row uses `numberToCreate`, with entity fields inside `overrides` or a referenced template.
Do not put order fields such as `retailerToken` at the row level: V2 does not pass them to entity creation.
The current source is `packages/core/data-creation-tools/src/orchestrator/configs/configV2.ts` in `Faire/frontend`.

```json
{
  "version": 2,
  "brands": [
    {
      "numberToCreate": 1,
      "label": "BRAND",
      "template": "templates/brand/brand_artisancandles.json",
      "products": [
        {
          "numberToCreate": 1,
          "label": "PRODUCT",
          "template": "templates/product/product_1.json"
        }
      ],
      "catalogs": [
        {
          "numberToCreate": 1,
          "overrides": {
            "s3Key": "faire-cli-data/artisancandles_clean.xlsx",
            "submitPendingRuns": true
          }
        }
      ]
    }
  ],
  "retailers": [
    {
      "numberToCreate": 1,
      "label": "RETAILER",
      "template": "templates/retailer/retailer_1.json"
    }
  ],
  "orders": [
    {
      "label": "ORDER",
      "numberToCreate": 1,
      "overrides": {
        "retailerToken": "$RETAILER",
        "brandTokens": ["$BRAND"],
        "productTokens": ["$PRODUCT"],
        "orderState": "DELIVERED"
      }
    }
  ],
  "conversations": [
    {
      "numberToCreate": 1,
      "overrides": {
        "retailerToken": "$RETAILER",
        "brandToken": "$BRAND",
        "messages": [
          { "sender": "RETAILER", "body": "Hi, question about my order." },
          { "sender": "BRAND", "body": "Hi! How can I help?" }
        ]
      }
    }
  ]
}
```

Template paths must match files already generated: `templates/brand/brand_[tokenAlias].json`,
`templates/retailer/retailer_[N].json`, `templates/product/product_[N].json`. After `copy-entity`,
use the paths that skill returned.

---

## Inclusion rules

| Requested                                    | Include                                                                                                                                  |
| -------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| catalog (brand copy)                         | `"catalogs"` array under the brand entry. Prefer `"s3Key"` and never persist local `.xlsx` files                                         |
| "include orders"                             | `"orders"` array at top level                                                                                                            |
| flash sale / return order                    | `"orders"`, `"returnOrders"`, and `"flashSales"` arrays (minimum shape below). More detail: `data-seeding/references/seed-flashsales.md` |
| "include messages" / "include conversations" | `"conversations"` array at top level                                                                                                     |
| none of the above                            | omit the section entirely                                                                                                                |

Minimum flash-sale / return-order shape (uses the same V2 row structure).
Wire `retailerToken` or create `retailers[]` when none is supplied:

```json
"orders": [
  {
    "label": "FS_ORDER",
    "numberToCreate": 1,
    "overrides": {
      "orderState": "DELIVERED",
      "retailerToken": "$RETAILER"
    }
  }
],
"returnOrders": [
  {
    "label": "FS_RETURN_ORDER",
    "numberToCreate": 1,
    "overrides": {
      "moveToDelivered": true,
      "brandOrders": [{ "token": "$FS_ORDER" }]
    }
  }
],
"flashSales": [
  {
    "label": "FS_FLASH_SALE",
    "numberToCreate": 1,
    "overrides": {
      "returnOrderToken": "$FS_RETURN_ORDER",
      "isWarehouseSale": false
    }
  }
]
```

---

## Validation checklist

Before writing the file, verify. If any check fails, return the violation as plain text to
`data-seeding` and halt — do not write any partial file:

1. Field names and enum values match `templateSchemas.dataTemplate` from the capabilities JSON.
2. The top-level template version is set to `"version": 2` for every new or enriched
   `data_template.json`.
3. Every label referenced in `orders`/`returnOrders`/`flashSales`/`conversations` matches an
   explicit `label` or, when that row's `numberToCreate` is greater than one, a V2-expanded form
   (`LABEL-1`, `LABEL-2`). The label must be defined in `brands`, `retailers`, `products`, or a
   block earlier in this order: brands → retailers → products → orders → returnOrders →
   flashSales → conversations.
4. For templates produced by `copy-entity`, brand and retailer `numberToCreate` values must be `1`. This
   check does not apply to fresh multi-entity templates.
5. `"s3Key"` paths start with `faire-cli-data/`.
6. Persistent data uses catalog `"s3Key"` references only; no `file` value points at a local
   `.xlsx` that would need to be committed.
7. Template paths are relative to the script directory with no leading `/`.
