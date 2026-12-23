# Seeding flash sales

Long-form reference for flash-sale seeding via V2 `data_template.json`. A flash sale is created from a **delivered return order**, which itself comes from a **delivered original order**.

## Do not copy or modify the flash sale brand

There is **one** special flash sale brand in the system. **Never copy, replicate, migrate, or otherwise manipulate that brand or existing flash sales.** This restriction does not apply to other brands — copying regular brands via `copy-entity` is fine.

Specifically for the flash sale brand:

- Do not run `copy-entity` on the flash sale brand.
- Do not generate brand templates, catalogs, or `data_template.json` edits for the flash sale brand.
- Do not copy or replay existing flash-sale inventory from staging.

Flash-sale seeding creates **new** inventory through the order → return → flash-sale chain only. If the user supplies the flash sale brand token, use it **only** as `brandTokens` on the order step — do not touch the brand itself.

## Prerequisite chain

Flash sales cannot be created in isolation. Build this dependency chain in order:

1. **Order** — place an order between a retailer and brand, then move it to `DELIVERED`.
2. **Return order** — create a return from that delivered order, then move the return to delivered (`moveToDelivered: true`).
3. **Flash sale** — create the flash sale from the delivered return order.

```text
brand + retailer + product
        ↓
   FS_ORDER (DELIVERED)
        ↓
FS_RETURN_ORDER (moveToDelivered: true)
        ↓
   FS_FLASH_SALE
```

## Using existing brands, retailers, and products

Flash-sale seeding only needs the order → return → flash-sale chain. Handle entities as follows:

| Entity   | If provided                                                                                                 | If not provided                                                                               |
| -------- | ----------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------- |
| Brand    | Wire the flash sale brand token into `brandTokens` on the order step only — never copy or modify that brand | Omit `brandTokens` — orders select a brand automatically. Do not create the flash sale brand. |
| Product  | Wire `productTokens` into `orders[].overrides`                                                              | Omit `productTokens` — orders handle product selection. Do not create products.               |
| Retailer | Wire `retailerToken` into `orders[].overrides` (token or `$LABEL`)                                          | Create a new `retailers[]` entry and reference its label in the order.                        |

**Never create, copy, or modify the flash sale brand.** Do not create products. Create a retailer only when none is supplied.

When a retailer is already available, the template only needs `orders[]`, `returnOrders[]`, and `flashSales[]` — omit `brandTokens` and `productTokens` unless the user provided them. Wire the retailer token into `orders[].overrides.retailerToken` (token or `$LABEL`).

When brand or product tokens are also provided, add `brandTokens` and/or `productTokens` to the same `orders[].overrides` block.

## V2 `data_template.json` blocks

Add three top-level arrays alongside `brands[]` and `retailers[]` with `"version": 2`:

| Block            | Purpose                                    | Key overrides                                                |
| ---------------- | ------------------------------------------ | ------------------------------------------------------------ |
| `orders[]`       | Original purchase order                    | `orderState: "DELIVERED"`, retailer/brand/product tokens     |
| `returnOrders[]` | Return created from the original order     | `moveToDelivered: true`, `brandOrders: [{ "token": "..." }]` |
| `flashSales[]`   | Flash sale inventory from the return order | `returnOrderToken`, `isWarehouseSale`                        |

Each block item uses `label`, `numberToCreate`, and `overrides` to wire entity references. Use `templateSchemas.dataTemplate` from the capabilities JSON as the authoritative schema for allowed fields, types, and enum values — call `discover-faire-data-capabilities` if unsure.

### When no retailer is provided

Create a `retailers[]` entry only when the user did not supply one. Do not add `brands[]` or `products[]` — omit `brandTokens` and `productTokens` from the order unless the user provided them.

Run via `faire create data --template data_template.json --output .env` or the data-seeder repo's `./run_script` for persistent requests.

## Label and reference rules

- `$FLASH_SALE_RETAILER` must match the `label` on a `retailers[]` entry when a retailer is created in the template.
- `brandTokens` and `productTokens` are optional — include them only when the user supplied brand or product tokens for the order step.
- `$FS_ORDER` references the `label` on the `orders[]` item — not a raw `bo_*` token at template time.
- `$FS_RETURN_ORDER` references the `label` on the `returnOrders[]` item.
- `returnOrderToken` in `flashSales[]` must reference the return-order label (`$FS_RETURN_ORDER`), not the original order.

## `isWarehouseSale`

Set `isWarehouseSale` in `flashSales[].overrides`:

- `false` — standard flash sale (default for most test cases)
- `true` — warehouse sale variant

## Validation checklist

Before executing, verify:

1. The original order override sets `orderState` to `"DELIVERED"`.
2. The return order sets `moveToDelivered: true` and references the original order label in `brandOrders`.
3. The flash sale references the return order label in `returnOrderToken`.
4. All `$LABEL` references resolve to labels defined earlier in the same template.
5. No `brands[]` or `products[]` blocks were added. A `retailers[]` block appears only when no retailer was provided.
6. The flash sale brand was not copied, replicated, or modified — only the order → return → flash-sale chain was created.
7. Field names and enum values match `templateSchemas.dataTemplate` from the capabilities JSON — call `discover-faire-data-capabilities` if unsure.
