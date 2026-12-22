# FBF Native Integration — Comprehensive Datadog Monitoring Guide

- **URL**: https://app.notion.com/p/31a2efb5c25a80d2ab03cc12079b249c?pvs=204
- **Path**: Value Pillar Hub / Fulfillment Hub / Fulfillment Hub Unfiled Docs / ShipBob Hub / ShipBob Native Integration / Onboarding
- **Last Edited**: 2026-03-05T16:56:40.812Z

---

Here is the result of "fetch" for the Page with URL https://app.notion.com/p/31a2efb5c25a80d2ab03cc12079b249c as of 2026-03-05T16:56:40.812Z:
<page url="https://app.notion.com/p/31a2efb5c25a80d2ab03cc12079b249c">
<ancestor-path></ancestor-path>
<properties>
{"title":"FBF Native Integration — Comprehensive Datadog Monitoring Guide"}
</properties>
<iconMetadata>null</iconMetadata>
<content>
<b>Validated 2026-03-05</b>

This guide covers monitors, log queries, and onboarding checklists for the ShipBob native integration. All queries validated against production Datadog data. Brand-filterable where <code>@brandToken</code> metadata exists.

---

## Architecture Overview

```javascript
                         PRODUCT SYNC (event-driven)
ProductEvent / ProductOptionEvent (catalogs)
  -> ProductEventConsumer / ProductOptionEventConsumer (shipping-worker)
    -> FulfillmentCreateOrUpdateProductJob -> FulfillmentCreateOrUpdateProductJobHandler
      -> FulfillmentProductService.createVendorProduct() -> ShipBob API

                         INVENTORY SYNC (scheduled, every 30 min)
FulfillmentSyncInventoryTask (shipping-worker)
  -> FulfillmentSyncInventoryJob -> FulfillmentSyncInventoryJobHandler
    -> ShipBob getInventoryLevels API (paginated)
      -> FulfillmentSyncInventoryPageJob -> FulfillmentSyncInventoryPageJobHandler
        -> InventoryServiceClient.resetInventoryUnitsAsync()

                         ORDER SYNC (two-phase)
Phase 1: BrandOrderCreateFulfillmentOrderAndRequestTask (backend-worker, every 15 min)
  -> BrandOrderCreateFulfillmentOrderAndRequestJob -> JobHandler
    -> RealFulfillmentOrdersService -> CreateFulfillmentRequestRPCAction (shipping-web)

Phase 2: PushFulfillmentRequestsToVendorTask (shipping-worker)
  -> PushFulfillmentRequestToVendorJob -> PushFulfillmentRequestToVendorJobHandler
    -> ShipBob createOrder API

                         SHIPMENT TRACKING (webhook-driven)
ShipBob -> POST /api/shipbob/webhook (shipping-web)
  -> ShipbobWebhookApi parses topic:
    order.shipped      -> ShipbobOrderShippedEventJob    -> ShipbobOrderShippedEventJobHandler (shipping-worker)
    order.shipment.*   -> ShipbobShipmentEventJob        -> ShipbobShipmentEventJobHandler (shipping-worker)

                         OLD INTEGRATION (rollback path)
ShipBob API call -> POST /external-api/fbf/{bo_token}/shipments (backend-web)
  -> ExternalMakersFulfilledByFaireService
```

### Services

| Service | Role |
| --- | --- |
| <code>shipping-worker</code> | Inventory sync, product sync (event consumers + job handlers), webhook job handlers, push fulfillment requests |
| <code>shipping-web</code> | Webhook endpoint, CreateFulfillmentRequest RPC |
| <code>backend-worker</code> | Order sync task + job handler (BrandOrderCreateFulfillmentOrderAndRequest), EasyPost tracker creation |
| <code>backend-web</code> | Backend shipment creation API (shipments-for-fulfillment), old integration API |

### Key Settings / Feature Flags

<table header-row="true">
<colgroup>
<col width="403" />
<col width="235" />
</colgroup>
<tr>
<td>
Setting
</td>
<td>
Purpose
</td>
</tr>
<tr>
<td>
<code>ENABLE_FBF_CATALOG_SYNC_260106</code>
</td>
<td>
Per-brand gate for product + inventory sync
</td>
</tr>
<tr>
<td>
<code>ENABLE_FBF_ORDER_PUSH_TO_SHIPPING_BY_BRAND_260201</code>
</td>
<td>
Per-brand gate for order push (Phase 1)
</td>
</tr>
<tr>
<td>
<code>ENABLE_FBF_REQUEST_PUSH_TO_VENDOR_251202</code>
</td>
<td>
Global gate for order push to ShipBob (Phase 2)
</td>
</tr>
<tr>
<td>
<code>DbFulfillmentSyncSettings.PRODUCT_SYNC</code>
</td>
<td>
Per-brand + vendor toggle
</td>
</tr>
<tr>
<td>
<code>DbFulfillmentSyncSettings.INVENTORY_SYNC</code>
</td>
<td>
Per-brand + vendor toggle
</td>
</tr>
<tr>
<td>
<code>DbFulfillmentSyncSettings.ORDER_SYNC</code>
</td>
<td>
Per-brand + vendor toggle
</td>
</tr>
<tr>
<td>
<code>DbFulfillmentSyncSettings.SHIPMENT_TRACKING_SYNC</code>
</td>
<td>
Per-brand + vendor toggle
</td>
</tr>
</table>

---

## Section 1: Product Sync Monitoring

Product sync is event-driven: when a product or product option changes in Catalogs, events fire and are consumed by <code>ProductEventConsumer</code> / <code>ProductOptionEventConsumer</code>, which publish <code>FulfillmentCreateOrUpdateProductJob</code> jobs.

### Success Signals

<table header-row="true">
<colgroup>
<col />
<col width="264.6640625" />
<col />
</colgroup>
<tr>
<td>
Signal
</td>
<td>
Query
</td>
<td>
Notes
</td>
</tr>
<tr>
<td>
Product events being processed
</td>
<td>
<code>"Processing * products with product events for * FBF brands" env:production service:shipping-worker</code>
</td>
<td>
Confirms event consumers are active
</td>
</tr>
<tr>
<td>
Product create/update job running
</td>
<td>
<code>"job finished" "FulfillmentCreateOrUpdateProductJobHandler" env:production</code>
</td>
<td>
Group by <code>status</code>
</td>
</tr>
<tr>
<td>
Product sync skipped (disabled)
</td>
<td>
<code>"Skipping product create/update - PRODUCT_SYNC not enabled" env:production</code>
</td>
<td>
Expected for brands without PRODUCT\_SYNC
</td>
</tr>
<tr>
<td>
Initial product push job running
</td>
<td>
<code>"job finished" "FulfillmentPushProductsJobHandler" env:production</code>
</td>
<td>
Only during initial onboarding
</td>
</tr>
</table>

### Failure Signals

<table header-row="true">
<colgroup>
<col />
<col width="261" />
<col />
</colgroup>
<tr>
<td>
Signal
</td>
<td>
Query
</td>
<td>
Severity
</td>
</tr>
<tr>
<td>
Product already exists in ShipBob
</td>
<td>
<code>"Cannot recover from ProductAlreadyExists error" env:production service:shipping-worker</code>
</td>
<td>
HIGH - product sync broken
</td>
</tr>
<tr>
<td>
Product not found in Catalogs
</td>
<td>
<code>"Product not found for token" env:production service:shipping-worker</code>
</td>
<td>
MEDIUM - stale event
</td>
</tr>
<tr>
<td>
Product sync lock contention
</td>
<td>
<code>"Product sync lock is currently held" env:production</code>
</td>
<td>
LOW - temporary
</td>
</tr>
<tr>
<td>
Job failures
</td>
<td>
<code>"job finished" "FulfillmentCreateOrUpdateProductJobHandler" env:production status:(warn OR error)</code>
</td>
<td>
HIGH if persistent
</td>
</tr>
</table>

### Brand-Filtered Queries

```javascript
# All product sync activity for a specific brand
"FulfillmentCreateOrUpdateProductJobHandler" env:production @brandToken:b_ddvc8mbc6w

# Product events for a brand
"Processing * products with product events" env:production service:shipping-worker
```

<b>Note</b>: Product sync for b\_ddvc8mbc6w returned 0 results in Datadog when searching by <code>@brandToken</code> — the <code>FulfillmentCreateOrUpdateProductJobHandler</code> does NOT log brandToken in metadata. The event consumers log the count but not per-brand. To monitor per-brand product sync, you'd need to search by specific product tokens.

### Recommended Monitors

1. <b>Product sync job failures</b> (P2):
   - Query: <code>"job finished" "FulfillmentCreateOrUpdateProductJobHandler" env:production status:error</code>
   - Alert: any occurrence in 1h window
   - Indicates product changes not reaching ShipBob

---

## Section 2: Inventory Sync Monitoring

Inventory sync runs every 30 minutes via <code>FulfillmentSyncInventoryTask</code>. It pages through ShipBob's inventory API and publishes per-page jobs.

### Success Signals

| Signal | Query | Notes |
| --- | --- | --- |
| Task published jobs | <code>"Published inventory sync jobs for FBF brands" env:production service:shipping-worker</code> | Shows total brands synced |
| Per-brand page jobs published | <code>"Published inventory sync page jobs" env:production @brandToken:b_ddvc8mbc6w</code> | <b>VALIDATED</b>: Shows totalPages and totalItems |
| Per-page processing complete | <code>"Processed inventory sync page" env:production @brandToken:b_ddvc8mbc6w</code> | Confirms page was processed |

<b>Validated</b>: For b\_ddvc8mbc6w, seeing "Published inventory sync page jobs" every 30 min with <code>totalPages=1, totalItems=50</code>. For b\_2ckovc944e, same pattern running since Feb 26.

### Failure Signals

| Signal | Query | Severity |
| --- | --- | --- |
| Unmatched vendor inventory IDs | <code>"Unmatched vendorInventoryId during inventory sync" env:production @brandToken:b_ddvc8mbc6w</code> | <b>ACTIVE</b>  • HIGH |
| Inventory sync job failures | <code>"job finished" "FulfillmentSyncInventoryJobHandler" env:production status:(warn OR error)</code> | HIGH |
| Inventory page job failures | <code>"job finished" "FulfillmentSyncInventoryPageJobHandler" env:production status:(warn OR error)</code> | HIGH |

<b>Current Issue (b\_ddvc8mbc6w)</b>: Seeing \~20 "Unmatched vendorInventoryId" errors PER sync cycle. This means ShipBob has inventory items that don't have matching <code>fulfillment_product_vendor_matches</code> entries. Likely cause: products in ShipBob that haven't been synced via product sync, or deleted products still active in ShipBob's inventory. Related to Jira FD-322273 (P0) and FD-322300 (P2).

### Brand-Filtered Queries

```javascript
# Full inventory sync lifecycle for a brand (task -> jobs -> pages)
"Published inventory sync page jobs" env:production @brandToken:b_ddvc8mbc6w
"Processed inventory sync page" env:production @brandToken:b_ddvc8mbc6w
"Unmatched vendorInventoryId during inventory sync" env:production @brandToken:b_ddvc8mbc6w

# Count unmatched items per sync cycle
"Unmatched vendorInventoryId during inventory sync" env:production @brandToken:b_ddvc8mbc6w
  -> Use "count" aggregation grouped by @vendorInventoryId to find which items are unmatched
```

### Recommended Monitors

1. <b>Inventory sync not running</b> (P1):
   - Query: <code>"Published inventory sync jobs for FBF brands" env:production</code>
   - Alert: 0 occurrences in 1h window (should be at least 2 per hour)
2. <b>Unmatched inventory items</b> (P2):
   - Query: <code>"Unmatched vendorInventoryId during inventory sync" env:production</code>
   - Alert: count > 0 in 30m window, group by <code>@brandToken</code>
   - Indicates inventory data not being applied to Faire products
3. <b>Inventory pagination fix validation</b> (temporary):
   - After PR #236275 merged (2026-03-05), verify <code>totalItems</code> in the "Published inventory sync page jobs" log increases for brands with >50 ShipBob inventory items
   - Previously, partial last pages caused early loop termination

---

## Section 3: Order Sync Monitoring

Order sync has two phases:

- <b>Phase 1</b> (backend-worker): Creates fulfillment order + request in Faire's shipping service
- <b>Phase 2</b> (shipping-worker): Pushes the fulfillment request to ShipBob as an order

### Phase 1 Success Signals

| Signal | Query | Notes |
| --- | --- | --- |
| Task execution | <code>@task:com.faire.orders.fulfillment.BrandOrderCreateFulfillmentOrderAndRequestTask env:production</code> | Every 15 min |
| Job published | <code>"Published brand order fulfillment jobs" env:production service:backend-worker</code> | Shows count of orders |
| No orders ready | <code>"No brand orders ready for fulfillment" env:production service:backend-worker</code> | Normal when no new orders |
| ORDER\_SYNC disabled | <code>"ORDER_SYNC is disabled for all brands" env:production</code> | Expected for brands without ORDER\_SYNC |
| CreateFulfillmentRequest RPC success | <code>service:shipping-web CreateFulfillmentRequest env:production status:info</code> | Group by <code>@http.status_code</code> |

### Phase 1 Failure Signals

| Signal | Query | Severity |
| --- | --- | --- |
| Job handler failures (RETRY) | <code>"job finished" "BrandOrderCreateFulfillmentOrderAndRequestJobHandler" env:production status:warn</code> | HIGH if persistent |
| Job handler failures (ABORTED) | <code>"job finished" "BrandOrderCreateFulfillmentOrderAndRequestJobHandler" env:production status:error</code> | CRITICAL |
| "Some product options are not mapped" | <code>"BrandOrderCreateFulfillmentOrderAndRequestJobHandler" "Some product options are not mapped" env:production</code> | <b>KNOWN ISSUE</b>  • tester product duplicates |
| RPC 400 errors | <code>service:shipping-web CreateFulfillmentRequest env:production status:warn</code> | HIGH |

<b>Known Issue</b>: The "Some product options are not mapped" errors were still occurring on 2026-03-02 from stuck orders with tester products. Related to Jira FD-320953 (P1).

### Phase 2 Success Signals

| Signal | Query | Notes |
| --- | --- | --- |
| Push task published jobs | <code>"Published fulfillment request push to vendor jobs" env:production</code> | Shows totalRequests |
| Push job handler success | <code>"job finished" "PushFulfillmentRequestToVendorJobHandler" env:production status:info</code> | <b>Note</b>: No results found in 7d — may not log on success |

### Phase 2 Failure Signals

| Signal | Query | Severity |
| --- | --- | --- |
| ORDER\_SYNC disabled skip | <code>"Skipping order push - ORDER_SYNC not enabled" env:production</code> | Expected for brands without ORDER\_SYNC |
| Push job failures | <code>"job finished" "PushFulfillmentRequestToVendorJobHandler" env:production status:(warn OR error)</code> | HIGH |

### Brand-Filtered Queries

```javascript
# For Phase 1 - look for the brand's orders in backend-worker
BrandOrderCreateFulfillmentOrderAndRequestJobHandler env:production
  (then search in the log details for brand order tokens)

# For Phase 2 - the PushFulfillmentRequestToVendorJobHandler doesn't log brandToken directly
# Search by fulfillment request token if known
```

### Recommended Monitors

1. <b>Order sync task stopped</b> (P1):
   - Query: <code>@task:com.faire.orders.fulfillment.BrandOrderCreateFulfillmentOrderAndRequestTask env:production</code>
   - Alert: 0 occurrences in 30m window
2. <b>Order sync job ABORTED</b> (P0):
   - Query: <code>"job finished" "BrandOrderCreateFulfillmentOrderAndRequestJobHandler" env:production status:error</code>
   - Alert: any occurrence
   - Means orders are failing to create fulfillment requests after all retries
3. <b>CreateFulfillmentRequest RPC errors</b> (P1):
   - Query: <code>service:shipping-web CreateFulfillmentRequest env:production @http.status_code:>=400</code>
   - Alert: count > 5 in 15m (to filter stuck order noise)

---

## Section 4: Shipment Tracking / Webhook Monitoring

Webhooks from ShipBob arrive at <code>/api/shipbob/webhook</code> and are routed by topic.

### Webhook Reception

| Signal | Query | Notes |
| --- | --- | --- |
| All webhooks (success) | <code>service:shipping-web "api/shipbob/webhook" env:production status:info</code> | Should see regular flow |
| All webhooks (failure) | <code>service:shipping-web "api/shipbob/webhook" env:production status:warn</code> | 400 = parse/validation error |
| Webhook topic logging | <code>"Publishing ShipBob webhook job" env:production</code> | <b>Only in non-production</b> |
| Legacy order skipped | <code>"Skipping legacy integration order" env:production</code> | Orders with bo\_ referenceId |

<b>Validated</b>: Seeing webhook 400s on 2026-03-03 (\~12 in one hour). These are from old orders whose webhooks can't be parsed or validated. Also seeing healthy 200s for new orders.

### order.shipped Handler

| Signal | Query | Notes |
| --- | --- | --- |
| Processing webhook | <code>"Processing ShipBob SHIPPED webhook" env:production</code> | Logs fulfillmentRequestToken, shipbobOrderId |
| SHIPMENT\_TRACKING\_SYNC disabled | <code>"Skipping shipment tracking webhook - SHIPMENT_TRACKING_SYNC not enabled" env:production</code> | Expected for brands without tracking |
| Tester products skipped | <code>"Skipping tester product in shipment" env:production</code> | Normal behavior |
| Backend shipment creation | <code>"Creating shipments for FBF" env:production service:backend-web</code> | Backend API called |
| Handler RETRY | <code>"job finished" "ShipbobOrderShippedEventJobHandler" env:production status:warn</code> | <b>VALIDATED</b>  • saw SQLGrammarException |
| Handler ABORTED | <code>"job finished" "ShipbobOrderShippedEventJobHandler" env:production status:error</code> | CRITICAL |
| No shipping transaction | <code>"No shipping transaction found for shipment" env:production</code> | ShipBob billing API timing |
| Multiple shipping transactions | <code>"Multiple shipping transactions found" env:production</code> | Unexpected billing state |
| Expected one new shipment token | <code>"Expected exactly one new shipment token" env:production</code> | Orphan DbShipment accumulation |
| Null shipment id | <code>"Received shipbob order.shipped webhook with null shipment id" env:production</code> | Bad webhook data |
| Null tracking | <code>"Received shipbob order.shipped webhook with null tracking number" env:production</code> | Bad webhook data |
| Empty shipment products | <code>"has no products" env:production service:shipping-worker</code> | Shipment has no product data |

### order.shipment.\* Handler (delivered, canceled, exception, on\_hold)

| Signal | Query | Notes |
| --- | --- | --- |
| Processing DELIVERED | <code>"Processing ShipBob DELIVERED webhook" env:production</code> | Logs fulfillmentShipmentToken |
| Processing CANCELED | <code>"Processing ShipBob CANCELED webhook" env:production</code> |  |
| Processing EXCEPTION | <code>"Processing ShipBob EXCEPTION webhook" env:production</code> | No action taken, just logged |
| Processing ON\_HOLD | <code>"Processing ShipBob ON_HOLD webhook" env:production</code> |  |
| Missing fulfillment shipment | <code>"Could not find fulfillment shipment for ShipBob external shipment id" env:production</code> | <b>VALIDATED</b>  • common error |
| Handler RETRY | <code>"job finished" "ShipbobShipmentEventJobHandler" env:production status:warn</code> |  |
| Handler ABORTED | <code>"job finished" "ShipbobShipmentEventJobHandler" env:production status:error</code> |  |
| Null delivery date | <code>"Received ShipBob DELIVERED webhook with null deliveryDate" env:production</code> | Uses current time as fallback |

### EasyPost Tracker Creation (downstream)

| Signal | Query | Notes |
| --- | --- | --- |
| Tracker creation failed (null) | <code>"EasyPost createTracker response: null" env:production</code> | <b>VALIDATED</b>  • frequent for FBF |
| Tracker creation success | <code>"EasyPost createTracker response:" -"null" env:production</code> | Look for tracker ID in response |

<b>Known Issue</b>: New integration webhooks fire BEFORE FedEx registers the tracking number. EasyPost returns null. <code>trackerCreationFailedAt</code> is set as terminal with no retry. Old integration has \~12 min delay which lets FedEx propagate. See Jira FD-321947 (P1, resolved).

### Recommended Monitors

1. <b>Webhook endpoint down</b> (P0):
   - Query: <code>service:shipping-web "api/shipbob/webhook" env:production</code>
   - Alert: 0 occurrences in 6h window (webhooks are sparse but should come regularly)
2. <b>Webhook 400 errors spike</b> (P1):
   - Query: <code>service:shipping-web "api/shipbob/webhook" env:production status:warn</code>
   - Alert: count > 10 in 1h window
3. <b>order.shipped handler failures</b> (P0):
   - Query: <code>"job finished" "ShipbobOrderShippedEventJobHandler" env:production status:error</code>
   - Alert: any occurrence
   - On success: NO logs are produced (handler doesn't log on success in prod)
4. <b>Missing fulfillment shipment</b> (P1):
   - Query: <code>"Could not find fulfillment shipment for ShipBob external shipment id" env:production</code>
   - Alert: any occurrence
   - Usually means order.shipped hasn't been processed yet
5. <b>Backend shipment creation API errors</b> (P1):
   - Query: <code>service:backend-web "shipments-for-fulfillment" env:production status:(warn OR error)</code>
   - Alert: any occurrence

---

## Section 5: Old Integration / Rollback Monitoring

The old integration (<code>ExternalMakersFulfilledByFaireService</code>) handles shipment creation via ShipBob's API call to Faire's <code>/external-api/fbf/{bo_token}/shipments</code> endpoint.

### Signals

| Signal | Query | Notes |
| --- | --- | --- |
| New integration active (skipping old) | <code>"Skipping old integration shipment creation - new integration active" env:production</code> | Normal for new integration orders |
| <b>ROLLBACK MODE</b> | <code>"Rollback mode: Old integration creating shipments for new integration order" env:production</code> | <b>VALIDATED</b>  • 10 occurrences on 2026-03-03 |
| Shipments added to shipped order | <code>"Shipments being added to an already shipped order" env:production</code> | Unusual state |

<b>IMPORTANT</b>: "Rollback mode" logs on 2026-03-03 22:17 indicate the old integration is creating shipments for orders that should use the new integration. This happens when <code>SHIPMENT_TRACKING_SYNC</code> is disabled for a brand but orders were created via the new integration flow.

### Recommended Monitors

1. <b>Rollback mode activated</b> (P1):
   - Query: <code>"Rollback mode" env:production</code>
   - Alert: any occurrence
   - Investigate immediately — means new integration tracking is broken or disabled

---

## Section 6: Credential Management

### Signals

| Signal | Query | Notes |
| --- | --- | --- |
| Credential refresh task | <code>@task:com.faire.fulfillment.tasks.FulfillmentRefreshCredentialsTask env:production</code> | Regular refresh |
| Refresh job success | <code>"job finished" "FulfillmentRefreshCredentialsJobHandler" env:production status:info</code> |  |
| Refresh job failure | <code>"job finished" "FulfillmentRefreshCredentialsJobHandler" env:production status:(warn OR error)</code> | Brands can't sync without valid creds |
| Token refresh error | <code>"Failed to refresh credentials" env:production service:shipping-worker</code> | ShipBob OAuth failure |

### Recommended Monitor

1. <b>Credential refresh failures</b> (P1):
   - Query: <code>"job finished" "FulfillmentRefreshCredentialsJobHandler" env:production status:error</code>
   - Alert: any occurrence
   - Without valid credentials, ALL syncs fail silently

---

## Section 7: Onboarding Checklist — What to Monitor When Adding a New Brand

When onboarding a new brand (e.g., <code>b_ddvc8mbc6w</code>), verify each sync flow in order:

### Step 1: Credentials & Settings (Day 0)

```javascript
# Verify credentials exist and are valid
FulfillmentRefreshCredentialsJobHandler env:production @brandToken:b_NEW_BRAND

# Verify sync settings are created
# (Check admin UI or DB: SELECT * FROM fulfillment_sync_settings WHERE brand_token = 'b_NEW_BRAND')
```

### Step 2: Product Sync (Day 0, starts immediately)

```javascript
# Check product events are being consumed
"Processing * products with product events" env:production service:shipping-worker

# Check for product creation failures
"job finished" "FulfillmentCreateOrUpdateProductJobHandler" env:production status:(warn OR error)

# Verify products have vendor matches (DB query)
# SELECT COUNT(*) FROM fulfillment_product_vendor_matches
#   WHERE brand_token_for_product IN (SELECT token FROM brands WHERE token = 'b_NEW_BRAND')
#   AND fulfillment_vendor = 'SHIPBOB';
```

### Step 3: Inventory Sync (after INVENTORY\_SYNC enabled)

```javascript
# Verify inventory sync is picking up the brand
"Published inventory sync page jobs" env:production @brandToken:b_NEW_BRAND

# Check page processing
"Processed inventory sync page" env:production @brandToken:b_NEW_BRAND

# Check for unmatched inventory (EXPECT SOME initially until product sync completes)
"Unmatched vendorInventoryId during inventory sync" env:production @brandToken:b_NEW_BRAND

# Verify totalItems matches expected ShipBob catalog size
# Look at the "totalItems" field in "Published inventory sync page jobs" metadata
```

### Step 4: Order Sync (after ORDER\_SYNC enabled)

```javascript
# When a test order is placed, verify the task picks it up
@task:com.faire.orders.fulfillment.BrandOrderCreateFulfillmentOrderAndRequestTask env:production

# Verify job handler succeeds (NOTE: no brand-specific filtering available here)
BrandOrderCreateFulfillmentOrderAndRequestJobHandler env:production

# Verify CreateFulfillmentRequest RPC succeeds
service:shipping-web CreateFulfillmentRequest env:production status:info

# Verify order pushed to ShipBob (Phase 2)
"Published fulfillment request push to vendor jobs" env:production
```

### Step 5: Shipment Tracking (after SHIPMENT\_TRACKING\_SYNC enabled)

```javascript
# After ShipBob ships an order, verify webhook arrives
service:shipping-web "api/shipbob/webhook" env:production status:info

# Verify shipped webhook handler processes successfully
"Processing ShipBob SHIPPED webhook" env:production

# Check that no handler failures occur
"job finished" "ShipbobOrderShippedEventJobHandler" env:production status:(warn OR error)

# Verify backend shipment creation
"Creating shipments for FBF" env:production service:backend-web

# Check EasyPost tracker creation (may fail initially due to FedEx timing)
"EasyPost createTracker" env:production
```

### Step 6: Delivered Flow (after shipment is delivered)

```javascript
# Verify delivered webhook arrives and is processed
"Processing ShipBob DELIVERED webhook" env:production

# Check for "Could not find fulfillment shipment" errors
"Could not find fulfillment shipment" env:production
```

---

## Section 8: Monitor vs. Dashboard — Decision Framework

Use this section to decide whether a signal belongs as a <b>Datadog Monitor</b> (alerts you) or a <b>Dashboard widget</b> (visual health check).

### When to use a Monitor

Create a Monitor when the signal is <b>actionable, rare, and indicates something is broken or degraded</b>. If the answer to <i>"Would I want to be woken up at 2 AM for this?"</i> is yes — it's a Monitor.

<b>How to create:</b> Monitors → New Monitor → Log Monitor → paste the query → set alert condition (threshold or absence) → set notification (Slack, PagerDuty, email). Add <code>@brandToken</code> as a group-by where supported for per-brand alerts.

| Monitor | Priority | Alert Type | Why it's a Monitor |
| --- | --- | --- | --- |
| Order sync job ABORTED | P0 | Any occurrence | Orders stuck, customer-facing impact |
| order.shipped handler ABORTED | P0 | Any occurrence | Shipments not created → orders never marked shipped |
| Webhook endpoint down | P0 | 0 occurrences in 6h | Total silence = endpoint crashed or SB stopped sending |
| Inventory sync not running | P1 | 0 occurrences in 1h | Silent failure, inventory drifts |
| Credential refresh failures | P1 | Any occurrence | All syncs break silently downstream |
| Rollback mode activated | P1 | Any occurrence | New integration tracking is broken or disabled |
| Webhook 400 spike | P1 | Count > 10 in 1h | Sudden increase = schema change or bad deploy |
| Order sync task stopped | P1 | 0 occurrences in 30m | Orders stop flowing to ShipBob |
| Product sync job failures | P2 | Any occurrence in 1h | Product changes not reaching ShipBob |

### When to use a Dashboard

Use a Dashboard for signals that are <b>continuous, expected, and useful for trend analysis or debugging</b> — things you look at proactively rather than react to.

<b>How to build:</b> Create a Timeboard (better for operational views). Organize by sync flow (Product → Inventory → Order → Webhooks → Errors → Rollback). Use Timeseries widgets grouped by <code>status</code> or <code>@brandToken</code>. Add a Query Value widget at the top for a quick "errors in last 1h" count.

<b>Dashboard-only signals (from Section 9 widgets):</b>

- All volume/throughput timeseries — product event processing, inventory pages processed, order task execution, webhook volume by status code, backend shipment creation
- Error breakdown widgets — missing fulfillment shipment, no shipping transaction, orphan shipment tokens, EasyPost null (useful for pattern recognition during debugging, but known/expected issues that would cause alert fatigue as monitors)
- Old integration skip / legacy webhook skip — normal operational signals, good trending but not alertable
- Per-brand inventory sync grouped by <code>@brandToken</code> — quick visual check for newly onboarded brands

### Gray area — Dashboard <i>and</i> Monitor

These signals belong on the dashboard for trend visibility <b>and</b> deserve a monitor with a higher threshold to avoid noise:

| Signal | Dashboard Use | Monitor Use |
| --- | --- | --- |
| Unmatched inventory items | Timeseries trend per brand | P2 monitor: count > 0 grouped by <code>@brandToken</code> (inventory is wrong) |
| CreateFulfillmentRequest RPC errors | Status code breakdown | P1 monitor: count > 5 in 15m (filters stuck-order noise) |
| Missing fulfillment shipment | Timeseries for visibility | P1 monitor: spike detection (shipped webhooks arriving before order processing) |
| Backend shipment creation API errors | Status code breakdown | P1 monitor: any occurrence |

---

## Section 9: Dashboard Widget Definitions

### Row 1: Product Sync

| Widget | Type | Query | Group By |
| --- | --- | --- | --- |
| Product event processing | Timeseries | <code>"Processing * products with product events" env:production service:shipping-worker</code> | - |
| Product job handler status | Timeseries | <code>"job finished" "FulfillmentCreateOrUpdateProductJobHandler" env:production</code> | <code>status</code> |

### Row 2: Inventory Sync

| Widget | Type | Query | Group By |
| --- | --- | --- | --- |
| Inventory sync page jobs published | Timeseries | <code>"Published inventory sync page jobs" env:production</code> | <code>@brandToken</code> |
| Inventory sync pages processed | Timeseries | <code>"Processed inventory sync page" env:production</code> | <code>@brandToken</code> |
| Unmatched vendor inventory IDs | Timeseries | <code>"Unmatched vendorInventoryId during inventory sync" env:production</code> | <code>@brandToken</code> |

### Row 3: Order Sync

| Widget | Type | Query | Group By |
| --- | --- | --- | --- |
| Order fulfillment task execution | Timeseries | <code>@task:com.faire.orders.fulfillment.BrandOrderCreateFulfillmentOrderAndRequestTask env:production</code> | - |
| Order job handler status | Timeseries | <code>"job finished" "BrandOrderCreateFulfillmentOrderAndRequestJobHandler" env:production</code> | <code>status</code> |
| CreateFulfillmentRequest RPC | Timeseries | <code>service:shipping-web CreateFulfillmentRequest env:production</code> | <code>@http.status_code</code> |
| Push to vendor task | Timeseries | <code>"Published fulfillment request push to vendor jobs" env:production</code> | - |

### Row 4: Webhooks & Shipment Tracking

| Widget | Type | Query | Group By |
| --- | --- | --- | --- |
| Webhook volume | Timeseries | <code>service:shipping-web "api/shipbob/webhook" env:production</code> | <code>@http.status_code</code> |
| order.shipped handler | Timeseries | <code>"job finished" "ShipbobOrderShippedEventJobHandler" env:production</code> | <code>status</code> |
| order.shipment.\* handler | Timeseries | <code>"job finished" "ShipbobShipmentEventJobHandler" env:production</code> | <code>status</code> |
| Backend shipment creation | Timeseries | <code>"Creating shipments for FBF" env:production service:backend-web</code> | - |
| Backend shipment API status | Timeseries | <code>service:backend-web "shipments-for-fulfillment" env:production</code> | <code>@http.status_code</code> |

### Row 5: Error Breakdown

| Widget | Type | Query | Group By |
| --- | --- | --- | --- |
| Missing fulfillment shipment | Timeseries | <code>"Could not find fulfillment shipment" env:production</code> | - |
| No shipping transaction | Timeseries | <code>"No shipping transaction found" env:production</code> | - |
| Orphan shipment tokens | Timeseries | <code>"Expected exactly one new shipment token" env:production</code> | - |
| EasyPost tracker null | Timeseries | <code>"EasyPost createTracker response: null" env:production</code> | - |

### Row 6: Old Integration / Rollback

| Widget | Type | Query | Group By |
| --- | --- | --- | --- |
| Old integration skip (normal) | Timeseries | <code>"Skipping old integration shipment creation" env:production</code> | - |
| <b>Rollback mode (alert)</b> | Timeseries | <code>"Rollback mode" env:production</code> | - |
| Legacy webhook skip | Timeseries | <code>"Skipping legacy integration order" env:production</code> | - |

---

## Section 9: Known Issues & Jira Tickets (as of 2026-03-05)

### Active / Recent Issues

| Jira | Priority | Summary | Status | Monitoring Impact |
| --- | --- | --- | --- | --- |
| FD-322273 | P0 | Inventory sync pagination + isActive filter | In Progress (PR #236275 merged) | "Unmatched vendorInventoryId" errors should decrease after deploy |
| FD-322300 | P2 | Inventory sync design can result in corrupt data | Not Started | Need to monitor for inventory count correctness |
| FD-321772 | P2 | Add idempotency check to order.shipped webhook | In Progress | Will prevent duplicate DbFulfillmentShipments |
| FD-320953 | P1 | Testers in orders cause fulfillment request failure | In Progress | "Some product options are not mapped" errors |
| FD-321947 | P1 | EasyPost tracker creation failing (timing) | Resolved | Monitor "EasyPost createTracker response: null" |
| FD-321549 | P0 | MySQL permissions for fulfillment\_shipment\_items | Resolved | SQLGrammarException errors should be gone |
| FD-321755 | P1 | Add logs to webhooks for observability | Resolved | Improved webhook logging |

### Historical Issues (resolved, useful for understanding error patterns)

| Jira | Summary | Root Cause |
| --- | --- | --- |
| FD-321550 | order.shipped webhook flow failure | SQLGrammarException on fulfillment\_shipment\_items (missing MySQL permissions) |
| FD-316632 | Handle partial shipments | order.shipped webhook with multiple shipments in forEach loop |
| FD-317788 | Product name/prefix not updated on case change | Product sync event handling |
| FD-317995 | ProductEvent race condition removes variants | Product sync ordering issue |
| FD-318690 | >3 options creates multiple ShipBob products | Product sync batch handling |
| FD-321440 | Tester products in inventory sync | Filter out tester SKUs |
| FD-321197 | HTML encoding in product names | Special character handling |
| FD-314448 | Draft products not getting inventory updated | Inventory sync filter |

---

## Section 10: Quick Reference — Copy-Paste Queries

### Brand-Specific Monitoring (replace BRAND\_TOKEN)

```javascript
# Inventory sync (best brand-level signal)
"Published inventory sync page jobs" env:production @brandToken:BRAND_TOKEN
"Processed inventory sync page" env:production @brandToken:BRAND_TOKEN
"Unmatched vendorInventoryId during inventory sync" env:production @brandToken:BRAND_TOKEN

# All shipping-worker logs for a brand
env:production @brandToken:BRAND_TOKEN service:shipping-worker

# Webhook handler logs (search by fulfillment request token)
"Processing ShipBob SHIPPED webhook" env:production @fulfillmentRequestToken:FREQ_TOKEN
"Processing ShipBob DELIVERED webhook" env:production @fulfillmentShipmentToken:FSHIP_TOKEN
```

### Global Health Check

```javascript
# Are all syncs running? (should see activity every 30 min)
"Published inventory sync jobs for FBF brands" env:production

# Any webhook failures in the last hour?
service:shipping-web "api/shipbob/webhook" env:production status:warn

# Any job handler failures?
"job finished" env:production service:shipping-worker status:error ("ShipbobOrderShippedEventJobHandler" OR "ShipbobShipmentEventJobHandler" OR "FulfillmentSyncInventoryJobHandler" OR "FulfillmentCreateOrUpdateProductJobHandler" OR "PushFulfillmentRequestToVendorJobHandler")

# Rollback mode active?
"Rollback mode" env:production
```

### Production Brands (as of 2026-03-05)

| Brand Token | Name | Status | Notes |
| --- | --- | --- | --- |
| <code>b_2ckovc944e</code> | A Million Elephants (test) | Active since Feb 24 | Has stuck orders (bo\_9yzu4dkpcb, bo\_75juq78awr) |
| <code>b_ddvc8mbc6w</code> | (new brand) | Onboarded Mar 4-5 | Inventory sync has unmatched IDs, rollback mode seen Mar 3 |

---

## Section 11: Tips & Gotchas

1. <b>Handler success is invisible</b>: <code>ShipbobOrderShippedEventJobHandler</code> and <code>ShipbobShipmentEventJobHandler</code> do NOT log on success in production. Absence of error logs = success. Only failures produce RETRY/ABORTED logs via the job framework.
2. <b>Webhook topic not logged in prod</b>: The <code>ShipbobWebhookApi</code> only logs the topic string (<code>"Publishing ShipBob webhook job. topic: ..."</code>) in non-production. In prod, you can't distinguish webhook types from the webhook endpoint logs alone.
3. <b>Search by handler class name</b>: Job framework logs use the pattern <code>job finished job.name=<HandlerClass> job.state=<DONE|RETRY|ABORTED></code>. Always search by handler class name, not by token or queue name.
4. <b>@brandToken filtering</b>: Works for inventory sync handlers (FulfillmentSyncInventoryJobHandler, FulfillmentSyncInventoryPageJobHandler) because they log <code>brandToken</code> in metadata. Does NOT work for order sync handlers or webhook handlers.
5. <b>status:warn = RETRY, status:error = ABORTED</b>: In job framework logs, <code>warn</code> means the job will be retried, <code>error</code> means it exhausted all retries.
6. <b>Inventory sync runs every 30 min</b>: If you don't see "Published inventory sync page jobs" for a brand for >1 hour, something is wrong (credentials expired, setting disabled, or task stopped).
7. <b>Product sync is event-driven, not scheduled</b>: Unlike inventory sync, product sync only runs when product/option events fire from Catalogs. No events = no sync activity (which is normal).
8. <b>EasyPost tracker timing</b>: For FBF shipments, EasyPost tracker creation often fails because the webhook fires before FedEx registers the tracking number. The old integration has a built-in \~12 min delay. Monitor "EasyPost createTracker response: null" for FBF shipments.
9. <b>Rollback mode</b>: If you see "Rollback mode" logs, it means the old integration (<code>ExternalMakersFulfilledByFaireService</code>) is creating shipments for orders that were supposed to use the new integration. This happens when SHIPMENT\_TRACKING\_SYNC is disabled or was recently toggled off.
10. <b>Pagination bug (fixed in PR #236275)</b>: Before this fix, inventory sync and product search would stop paginating if the last page had fewer items than pageSize, even when a next cursor existed. Also, deleted ShipBob products were being included in inventory sync (now filtered with <code>isActive=true</code>).
</content>
</page>
