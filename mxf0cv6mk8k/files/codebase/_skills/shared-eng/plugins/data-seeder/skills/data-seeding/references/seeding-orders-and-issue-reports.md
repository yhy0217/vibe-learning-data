# Seeding orders and issue reports

Long-form reference for order-state and issue-report seeding. Discovery source: [Faire/frontend#58590](https://github.com/Faire/frontend/issues/58590) (DamagedAndMissingState UAT seeding on `new_staging`, verified with `faire-cli` `2024.0.20260525144923`).

## Desired state → how to achieve it

| Desired state                                                              | Approach                                                                                         |
| -------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------ |
| `NEW`, `BRAND_CONTACTED`, `PROCESSING`, `SHIPPED`, `DELIVERED`, `CANCELED` | Set `orderState` on `faire create order` or in V2 `orders[]`                                     |
| `DAMAGED`, `MISSING`, `NEVER_ARRIVED`                                      | Create order in `DELIVERED`, then POST issue report with matching `type`                         |
| Replacement order linked to original                                       | POST issue report with `"action": "REPLACE"` — response includes `replacement_brand_order_token` |
| `BACKORDERED`, `RETURN`, `MARKDOWN`, clawback/payout states                | No reliable CLI/API path — use **admin2 UI** (see [Gaps & escalation](#gaps--escalation))        |

## `faire create order` (preferred for brand pinning)

`faire create order` honors `--brandTokens` on current CLI builds. Use it when orders must target a specific seeded brand and retailer.

Payment terms are template fields, not CLI flags. `faire create order` does not expose
`--orderPaymentTerm`; without a template, the order defaults to `PAYMENT_ON_SHIPMENT`.
For NET60, put the order configuration in a JSON file:

```json
{
  "retailerToken": "r_abc123",
  "brandTokens": ["b_xyz789"],
  "productTokens": ["p_def456"],
  "numOrders": 2,
  "orderState": "DELIVERED",
  "orderPaymentTerm": "NET60",
  "payInvoice": false,
  "restorePaymentTermAfterPlacement": false
}
```

Save it as `/tmp/data-seeder/order-template.json`, then run:

```bash
faire create order \
  --template /tmp/data-seeder/order-template.json \
  --prompt false \
  --output /tmp/data-seeder/orders.env
```

### Supported enums (`orderTemplate.json`)

- **`orderState`:** `NEW` | `BRAND_CONTACTED` | `PROCESSING` | `SHIPPED` | `DELIVERED` | `CANCELED`
- **`orderPaymentTerm`:** `NET60` | `PAYMENT_ON_SHIPMENT`

Additional `orderTemplate.json` fields: `payInvoice`, `reviews`, `restorePaymentTermAfterPlacement`, `returnableProductsOnly`, `updateEntityTimestamp`, `forceNewEntity`.

### Unpaid invoice verification

`payInvoice: false` skips the seeder's manual payment step; it does not prevent backend
automatic charges. A retailer's NET60 setting does not prove the order has NET60 terms.

Before reporting an unpaid invoice as ready, read back its `payment_term` from
`GET /api/brand-order/{brand_order_token}`. Then call `GET /api/retailer/invoices-summary`
as the retailer user after all requested post-steps, including instrument changes.
Require the target invoice to be unpaid and payable with a positive balance.
Report the verified amount and currency, including discounts, rather than an estimate from
product prices. A skipped payment step, successful creation, or generated token is not this proof.
If the invoice was charged or the checks fail, do not hand it off as ready.

## V2 `orders[]` in `data_template.json`

V2 supports a top-level `orders[]` array alongside `brands[]` and `retailers[]`, with `"version": 2`.
Each row uses `numberToCreate` and places `orderTemplate.json` fields inside `overrides`, or loads them from `template`.
Do not copy standalone `faire create order` arguments into the row itself.
See `build-data-template` for the shared V2 row and label rules.

### Example `data_template.json`

```json
{
  "version": 2,
  "brands": [
    {
      "numberToCreate": 1,
      "label": "TEST_BRAND",
      "template": "templates/brand/brand.json",
      "products": [
        {
          "numberToCreate": 2,
          "label": "PRODUCT",
          "template": "templates/product/product_1.json"
        }
      ]
    }
  ],
  "retailers": [
    {
      "numberToCreate": 1,
      "label": "TEST_RETAILER",
      "template": "templates/retailer/retailer.json"
    }
  ],
  "orders": [
    {
      "label": "TEST_ORDER",
      "numberToCreate": 2,
      "overrides": {
        "retailerToken": "$TEST_RETAILER",
        "brandTokens": ["$TEST_BRAND"],
        "productTokens": ["$PRODUCT-1", "$PRODUCT-2"],
        "orderState": "DELIVERED",
        "orderPaymentTerm": "NET60",
        "payInvoice": true
      }
    }
  ]
}
```

Run via `faire create data --template data_template.json --output .env` or the data-seeder repo's `./run_script` for persistent requests.

## `faire orders` — divergence from `faire create order`

The singular **`faire orders`** command (not `faire create order`) exposes a larger `orderState` enum:

`NEW` | `CANCELED` | `BRAND_CONTACTED` | `PROCESSING` | `SHIPPED` | `DELIVERED` | `BACKORDERED` | `NEVER_ARRIVED` | `DAMAGED` | `MISSING` | `RETURN` | `MARKDOWN`

It also supports `orderItemIssueAction` of `CANCEL` | `REPLACE` and `--ineligible` / `--due` flags.

**Do not use `faire orders` when brand pinning is required.** It samples brands randomly and **ignores `--brandTokens`**, so it cannot deterministically target a seeded brand. Prefer `faire create order` + issue-report POST for DAMAGED/MISSING/NEVER_ARRIVED states.

## Issue reports via `faire api call`

There is no `issueReports[]` block in `dataTemplateV2.json` and no `faire create issueReport` CLI. Issue reports are a **post-step** after order creation.

### Step 1: Get order-item tokens

```bash
faire api call -x GET "/api/brand-order/{brand_order_token}"
```

Read `orders[].items[].token` (`oi_*`) from the response.

### Step 2: POST issue report

Same endpoint admin2's "Report Issue" modal uses (`packages/admin/admin/src/views/brand-order/brand-order-items/actions/report-issue/ReportIssueState.ts:393` in `Faire/frontend`).

```bash
faire api call -x POST \
  "/api/brand-order-issue-reports/{brand_order_token}/issue-reports" \
  --body '{
    "action": "CANCEL",
    "issues": [
      {
        "order_item_token": "oi_abc123",
        "quantity": 1,
        "type": "DAMAGED",
        "image_urls": [],
        "note": "Seeded for UAT",
        "includes_tester": false
      }
    ]
  }'
```

### Request body schema

```json
{
  "action": "CANCEL | REPLACE",
  "issues": [
    {
      "order_item_token": "oi_...",
      "quantity": 1,
      "type": "DAMAGED | NEVER_ARRIVED",
      "image_urls": [],
      "note": "string",
      "includes_tester": false
    }
  ]
}
```

- **`action`:** `CANCEL` | `REPLACE`
- **`type`:** `DAMAGED` | `NEVER_ARRIVED`

With `"action": "REPLACE"`, the response includes `replacement_brand_order_token` (`bo_*`), automatically creating a linked replacement order.

### Example: damaged item on a delivered order

```bash
# 1. Create delivered order (inline in data_template.json or standalone)
faire create order \
  --retailerToken r_retailer \
  --brandTokens b_brand \
  --productTokens p_product \
  --numOrders 1 \
  --orderState DELIVERED \
  --prompt false \
  --output /tmp/seed.env

source /tmp/seed.env
# Assume BRAND_ORDER_1_TOKEN=bo_... from output

# 2. Fetch order items
faire api call -x GET "/api/brand-order/${BRAND_ORDER_1_TOKEN}"

# 3. Report damaged issue (replace oi_... with token from step 2)
faire api call -x POST \
  "/api/brand-order-issue-reports/${BRAND_ORDER_1_TOKEN}/issue-reports" \
  --body '{
    "action": "CANCEL",
    "issues": [
      {
        "order_item_token": "oi_...",
        "quantity": 1,
        "type": "DAMAGED",
        "image_urls": [],
        "note": "Damaged-missing UAT seed",
        "includes_tester": false
      }
    ]
  }'
```

Requires an admin SSO session (or cloud E2E admin credentials).

## Gaps & escalation

These states cannot be reliably seeded via CLI or admin API today. **Escalate to admin2 UI** instead of attempting workarounds.

### `clawback_due_at` initialization

- `POST .../brand-accept` requires **brand authentication** — admin calls return **401**.
- Brand-owner sign-up (`createOwnerUserAndAcceptTerms`) fails with **`400 "User already logged in"`** whenever data-seeder runs from an admin SSO shell, so brand-accept cannot be driven programmatically either.
- This transitively blocks **`clawback_due_at`** population on fresh issue reports.
- Admin-callable `PATCH /api/brand-order-issue-reports/{ir_*}/clawback-due-at` exists but **only updates an existing non-null value** (admin2 date picker is `disabled={!clawbackDueAt}` — see `packages/admin/admin/src/views/brand-order-issue-report/action/UpdateClawbackDueAtAction.tsx:118` in `Faire/frontend`).

### No admin write paths for advanced payout/clawback states

No admin write paths found (via `faire api ls`) for:

- `clawback_payment`
- `payout_due_at` overrides
- Nulling `total_amount` on an existing `BrandOrderIssueReport`

Agents seeding "already-clawed-back", "payout-future", or "no total amount" states should use **admin2 UI** upfront.

### No declarative issue-report seeding

- No `issueReports[]` array in `dataTemplateV2.json`
- No `faire create issueReport` CLI command

Issue reports remain a manual post-step using `faire api call` after `faire create order` or `faire create data`. Follow-up work to add declarative support lives in the faire-cli repo, not this plugin.
