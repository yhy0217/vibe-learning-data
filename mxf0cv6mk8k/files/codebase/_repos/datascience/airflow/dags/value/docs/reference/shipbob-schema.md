# SHIPBOB schema reference

Schema: `RAW_SHIPBOB` (dedicated to this pipeline; table names keep the `shipbob_`
prefix for consistency with the DAG and task names).

Two-layer design: raw landing (full payload, safety net) + structured (typed,
contract-checked, what consumers query).

### `RAW_SHIPBOB.SHIPBOB_RAW_INVOICES`

One row per invoice from `GET /invoices`.

| Column | Type | Notes |
|---|---|---|
| `INVOICE_ID` | VARCHAR | Upsert key |
| `RAW_PAYLOAD` | VARCHAR | Full invoice JSON as text (`PARSE_JSON` on read) |
| `_INSERTED_AT` | TIMESTAMP_NTZ | Load time |
| `_SOURCE_WINDOW_START` | DATE | `FromDate` used for this fetch |
| `_SOURCE_WINDOW_END` | DATE | `ToDate` used for this fetch |

### `RAW_SHIPBOB.SHIPBOB_RAW_INVOICE_TRANSACTIONS`

One row per transaction from `POST /transactions:query`.

| Column | Type | Notes |
|---|---|---|
| `INVOICE_ID` | VARCHAR | Upsert key (composite) |
| `TRANSACTION_ID` | VARCHAR | Upsert key (composite) |
| `RAW_PAYLOAD` | VARCHAR | Full transaction JSON as text (`PARSE_JSON` on read) |
| `_INSERTED_AT` | TIMESTAMP_NTZ | Load time |
| `_SOURCE_WINDOW_START` | DATE | Window used for this fetch |
| `_SOURCE_WINDOW_END` | DATE | Window used for this fetch |

### `RAW_SHIPBOB.SHIPBOB_INVOICES`

Upsert key: `invoice_id`. Populated from `SHIPBOB_RAW_INVOICES` via
`PARSE_JSON(raw_payload)` casts — no second API call. Every column is contract
`not_null`; `INVOICE_ID` is additionally `unique`.

| Column | Type |
|---|---|
| `INVOICE_ID` | VARCHAR |
| `INVOICE_DATE` | DATE |
| `INVOICE_TYPE` | VARCHAR |
| `AMOUNT` | FLOAT |
| `CURRENCY_CODE` | VARCHAR |
| `RUNNING_BALANCE` | FLOAT |
| `_INSERTED_AT` | TIMESTAMP_NTZ — freshness SLA column |

### `RAW_SHIPBOB.SHIPBOB_INVOICE_TRANSACTIONS`

Upsert key: `(invoice_id, transaction_id)`. Populated the same way, from
`SHIPBOB_RAW_INVOICE_TRANSACTIONS`.

Columns without a nullability note are contract `not_null`; the rest are legitimately
nullable, backed by real observed null rates (in parens).

| Column | Type |
|---|---|
| `INVOICE_ID` | VARCHAR |
| `TRANSACTION_ID` | VARCHAR — Shipbob transaction ID (ULID), `unique` |
| `AMOUNT` | FLOAT |
| `CHARGE_DATE` | DATE |
| `CHARGE_START_DATE` | DATE — nullable (~5% null; range-billed transactions only) |
| `CHARGE_END_DATE` | DATE — nullable (~5% null; range-billed transactions only) |
| `CURRENCY_CODE` | VARCHAR |
| `TRANSACTION_TYPE` | VARCHAR |
| `TRANSACTION_SUB_TYPE` | VARCHAR — nullable (~100% null; rarely used) |
| `TRANSACTION_FEE` | VARCHAR |
| `REFERENCE_ID` | VARCHAR — sentinel values (`0`/`"0"`/`"None"`/null) normalized to `""` |
| `REFERENCE_TYPE` | VARCHAR — nullable (~86% null; empty whenever REFERENCE_ID is empty) |
| `FULFILLMENT_CENTER` | VARCHAR — nullable (rare; 2 of 228k rows observed null) |
| `INVOICED_STATUS` | BOOLEAN |
| `INVOICE_DATE` | DATE |
| `INVOICE_TYPE` | VARCHAR |
| `MASTER_ORDER_ID` | VARCHAR — nullable (~86% null; order-related transactions only) |
| `STORE_ORDER_ID` | VARCHAR — nullable (~87% null; order-related transactions only) |
| `ORDER_TYPE` | VARCHAR — nullable (~86% null; order-related transactions only) |
| `SALES_CHANNEL` | VARCHAR — nullable (~87% null; order-related transactions only) |
| `PO_ID` | VARCHAR — nullable (~100% null; rarely populated) |
| `ADDITIONAL_DETAILS_JSON` | VARCHAR — opaque blob, not parsed; nullable (0% null observed; null when the API sends the field absent or JSON null) |
| `TAXES_JSON` | VARCHAR — opaque blob, not parsed; nullable (0% null observed; null when the API sends the field absent or JSON null) |
| `_INSERTED_AT` | TIMESTAMP_NTZ — freshness SLA column |

`ADDITIONAL_DETAILS_JSON` / `TAXES_JSON` are not parsed into structured columns — no
field in either blob (e.g. labor hours) is reliably typed or consistently shaped across
rows.

---

The tables below come from `shipbob_ingest_inventory` (catalog / FAI), not the billing
pipeline. Both are **rebuilt** each run, so each holds exactly one snapshot — there is
no history. Field semantics: `docs/explanation/shipbob-fai-field-semantics.md`.

### `RAW_SHIPBOB.SHIPBOB_RAW_INVENTORY`

One row per item from `GET /2026-07/inventory` (~70k).

| Column | Type | Notes |
|---|---|---|
| `INVENTORY_ID` | VARCHAR | Extracted from payload; `unique` |
| `RAW_PAYLOAD` | VARCHAR | Full item JSON as text (`PARSE_JSON` on read) |
| `_INSERTED_AT` | TIMESTAMP_NTZ | Load time |

### `RAW_SHIPBOB.SHIPBOB_RAW_PRODUCTS`

One row per product from `GET /2026-07/product` (~46k). Variants stay nested.

| Column | Type | Notes |
|---|---|---|
| `PRODUCT_ID` | VARCHAR | Extracted from payload; `unique` |
| `RAW_PAYLOAD` | VARCHAR | Full product JSON as text, variants included |
| `_INSERTED_AT` | TIMESTAMP_NTZ | Load time |

### `RAW_SHIPBOB.SHIPBOB_INVENTORY`

Primary key: `inventory_id`. From `SHIPBOB_RAW_INVENTORY` via `PARSE_JSON` casts.
The FAI table most consumers want.

| Column | Type |
|---|---|
| `INVENTORY_ID` | VARCHAR — `unique` |
| `USER_ID` | VARCHAR — the brand, as Shipbob maintains it; not a Faire brand token |
| `NAME` | VARCHAR |
| `SKU` | VARCHAR |
| `BARCODE` | VARCHAR — often empty string |
| `IS_CASE` | BOOLEAN — stored in cases; **not** `FULFILLMENT_IS_CASE_PICK` |
| `IS_LOT` | BOOLEAN |
| `DIMENSION_LENGTH` / `_WIDTH` / `_HEIGHT` | FLOAT |
| `DIMENSION_UNIT` | VARCHAR — `'in'` |
| `DIMENSIONS_VALIDATED` | BOOLEAN — **the Cubiscan flag** |
| `DIMENSIONS_IS_LOCKED` | BOOLEAN |
| `WEIGHT_VALUE` | FLOAT |
| `WEIGHT_UNIT` | VARCHAR — `'oz'` |
| `VARIANT_IS_ACTIVE` / `_IS_BUNDLE` / `_IS_DIGITAL` | BOOLEAN |
| `HAZMAT_IS_HAZMAT` / `HAZMAT_VALIDATED` | BOOLEAN |
| `_INSERTED_AT` | TIMESTAMP_NTZ — freshness SLA column |

`SKU`, `NAME`, and `BARCODE` are not contract `not_null` pending observed fill rates.

### `RAW_SHIPBOB.SHIPBOB_PRODUCT_VARIANTS`

Primary key: `variant_id` (~67k). Variant grain, product attributes denormalized.
Joins to `SHIPBOB_INVENTORY` on `INVENTORY_ID` (~95% coverage).

Notable columns — the full 51 are in `checks/product_variants_contract.yaml`:

| Column | Type | Notes |
|---|---|---|
| `VARIANT_ID` | VARCHAR | `unique` |
| `PRODUCT_ID` / `USER_ID` | VARCHAR | |
| `INVENTORY_ID` | VARCHAR | Join key; 42 variants point at absent items |
| `SKU` / `UPC` / `GTIN` / `STATUS` | VARCHAR | |
| `PACKAGING_REQUIREMENT_NAME` | VARCHAR | **is-fragile**: `'IsFragile'` |
| `DIMENSION_SOURCE` | VARCHAR | `'ShipbobScan'` (Cubiscan), `'SFNOps'`, `'UserEntry'` |
| `DIMENSION_UNIT` | VARCHAR | `'inch'` here, `'in'` on `SHIPBOB_INVENTORY` |
| `FULFILLMENT_IS_CASE_PICK` | BOOLEAN | Pick method; **not** `IS_CASE` |
| `CREATED_ON` / `UPDATED_ON` | TIMESTAMP_NTZ | `UPDATED_ON` is **not** a measurement time |
| `*_JSON` (12 columns) | VARCHAR | Nested objects/lists as JSON text, unparsed |
| `_INSERTED_AT` | TIMESTAMP_NTZ | Freshness SLA column |

The 12 `*_JSON` columns (customs, allergens, barcodes, channel metadata, bundles,
return preferences, …) are landed verbatim rather than exploded into child tables.

---

The tables below come from `shipbob_ingest_inventory_daily_snapshot` (Power BI
occupancy), not the REST catalog. Both are **amended** on `snapshot_date`, the
source as-of day; a run replaces the days it pulled (new days past the Snowflake
watermark, or the days named on the trigger).
Field semantics: `docs/explanation/shipbob-inventory-daily-snapshot.md`.

### `RAW_SHIPBOB.SHIPBOB_RAW_INVENTORY_DAILY_SNAPSHOT`

Production table. Off production (`RUN_ENV != PRODUCTION`) the DAG amends
`ETL_DATASCIENCE.SHIPBOB_RAW_INVENTORY_DAILY_SNAPSHOT` instead — same columns —
because personal DS roles cannot create `RAW_SHIPBOB`.

One row per Power BI `InventoryDailySnapshot` occupancy record (inventory × bin ×
fulfillment center) per as-of day. ~17k all-FC rows per day on 2026-09-20.

| Column | Type | Notes |
|---|---|---|
| `SNAPSHOT_DATE` | DATE | Source as-of day (payload `snapshotdate` as a UTC date). Amend fill condition |
| `INVENTORY_ID` | VARCHAR | Extracted from payload; text (PBI types it as text) |
| `FULFILLMENT_CENTER_ID` | VARCHAR | Elwood / MDW-12 is `289` |
| `BIN_NUMBER` | VARCHAR | Human WMS address |
| `RAW_PAYLOAD` | VARCHAR | Full model row as JSON text (`PARSE_JSON` on read) |
| `_INSERTED_AT` | TIMESTAMP_NTZ | Load time |

### `RAW_SHIPBOB.SHIPBOB_INVENTORY_DAILY_SNAPSHOT`

Typed flatten of the raw table for the same `snapshot_date` slices. Off production:
`ETL_DATASCIENCE.SHIPBOB_INVENTORY_DAILY_SNAPSHOT`. Recs/sim consume this, not
`RAW_PAYLOAD`. Grain unique on `(snapshot_date, inventory_id, bin_number,
fulfillment_center_id)` — lots do not split it.

| Column | Type | Notes |
|---|---|---|
| `SNAPSHOT_DATE` | DATE | Source as-of day (payload `snapshotdate` as a UTC date). Amend fill condition |
| `SOURCE_SNAPSHOT_AT` | TIMESTAMP_NTZ | Payload `snapshotdate` normalized to UTC. Never null; its date equals `SNAPSHOT_DATE` |
| `INVENTORY_ID` | VARCHAR | From the raw table, not re-parsed |
| `FULFILLMENT_CENTER_ID` | VARCHAR | Elwood / MDW-12 is `289` |
| `BIN_NUMBER` | VARCHAR | Human WMS address |
| `QUANTITY` | FLOAT | Pieces in the bin |
| `PACKAGE_TYPE` | VARCHAR | Payload `packagetype` (e.g. Shelf) |
| `SHELF_ID` | VARCHAR | Payload `shelfid`. Not a substitute for `BIN_NUMBER` |
| `SKU` | VARCHAR | Payload sku; canonical bag join is still `_by_fc` |
| `USER_ID` | VARCHAR | ShipBob merchant user id |
| `ITEM_NAME` | VARCHAR | Label, not a key |
| `CHILD_ACCOUNT_NAME` | VARCHAR | Label, not a key |
| `LOT_DATE` | TIMESTAMP_NTZ | Attribute; not in the grain |
| `LOT_NUMBER` | VARCHAR | Attribute; not in the grain |
| `_INSERTED_AT` | TIMESTAMP_NTZ | Load time |

---

### `RAW_SHIPBOB.SHIPBOB_RAW_INVENTORY_REPLEN` / `RAW_SHIPBOB.SHIPBOB_INVENTORY_REPLEN`

From the Inventory Replen branch of `shipbob_ingest_inventory_daily_snapshot`
(Power BI `Inventory Replen`, not the REST catalog). One row per bin-to-bin tote
move at MDW-12 (FC 289), keyed by `DROPOFF_IN_LOG_ID` and amended over a rolling
`DROPOFF_DATE` window. Off production: the same names in `ETL_DATASCIENCE`.
Join to inventory on `INVENTORY_ID`, never on SKU; the payload has neither a SKU
nor a fulfillment center column. Details:
`docs/reference/shipbob-ingest-inventory-daily-snapshot-dag.md`.

The raw table holds `DROPOFF_IN_LOG_ID`, `INVENTORY_ID`, `DROPOFF_DATE`,
`RAW_PAYLOAD` (associate names already SHA-256 hashed) and `_LOADED_AT`. The typed table adds `WEEK_START`,
`PICKUP_LOCAL`, `DROPOFF_LOCAL` (FC local time, not UTC), `MINUTES_IN_TOTE`,
`MOVE_TYPE`, `ACTION_REFERENCE_ID`, `TOTE`, `SOURCE_BIN` / `SOURCE_LEVEL` and
before/after quantities, `DEST_BIN` / `DEST_LEVEL` and before/after quantities,
`UNITS_MOVED`, the other log ids, and the pickup and drop-off associate names as SHA-256 hashes (PII; tag as PII in the Airflow 3 contract).

---

### `RAW_SHIPBOB.SHIPBOB_RAW_PICK_ROWS` / `RAW_SHIPBOB.SHIPBOB_PICK_ROWS`

From the pick-rows branch of `shipbob_ingest_inventory_daily_snapshot`.
A pick row is one row of Power BI `Inv_PicktimeAverage`, which represents one pick scan.
A pick line in the stow recommender is one shipment's picks of one SKU.
The raw table keeps every source
row, including copies of a pick. The typed table keeps one row per key
`(PICK_GROUP_ID, ORDER_ID, INVENTORY_ID, BIN_ID, PICKED_AT)`. It keeps the
lowest `PICK_SEQ` so the row points to the real previous pick. Raw payload
text and load timestamp break ties. Power BI keeps
about four weeks, so these tables are the permanent copy. A run replaces whole
`PICK_DATE` days (the UTC date of `InsertDate`). Off production: the same names
in `ETL_DATASCIENCE`. Details:
`docs/reference/shipbob-ingest-inventory-daily-snapshot-dag.md`.

The raw table holds `PICK_DATE`, `ORDER_ID`, `INVENTORY_ID`, `RAW_PAYLOAD` (all
14 source columns) and `_LOADED_AT`. The typed table adds `PICKED_AT` (UTC),
`PICK_TYPE` (`ClusterPick` or `SingleOrderPick`), `CLUSTER_ID` (the cluster cart;
`0` on a SingleOrderPick row), `PICK_GROUP_ID`, `PICK_SEQ`, `ITEM_NAME`,
`INVENTORY_ID_AND_ITEM_NAME`, `BIN_ID`, `PREVIOUS_BIN_ID`, `PREVIOUS_PICKED_AT`,
`MINUTES_SINCE_PREVIOUS_PICK` and `EMPLOYEE_ID`.

- `ORDER_ID` is the ShipBob shipment id: it equals `SHIPBOB_SHIPMENT_ID` in
  `SHIPBOB_INVENTORY_HISTORY_EVENTS`, and `PICKED_AT` equals the scan's
  `EVENT_AT` to the millisecond.
- The payload has no fulfillment center column and no quantity. Every pick so
  far matches an OrderPicked scan of MDW-12 (FC 289). Take units from the scans.
- `PICK_SEQ`, `PREVIOUS_BIN_ID`, `PREVIOUS_PICKED_AT` and
  `MINUTES_SINCE_PREVIOUS_PICK` are computed by ShipBob's model and can change
  between refreshes. `MINUTES_SINCE_PREVIOUS_PICK` is capped at 10.
- `EMPLOYEE_ID` is the SHA-256 hex of ShipBob's numeric associate id. The raw
  payload already contains the hash in `employeeid`. The hash is stable for
  grouping by associate and does not join directly to the plain id. A null or
  blank source id stays null.

### `RAW_SHIPBOB.SHIPBOB_PICK_METHOD_COVERAGE_DAILY`

From the same branch. One row per Elwood-local (America/Chicago) pick day and
pick method, seven rows for every day with a picked shipment at FC 289. Columns:
`PICK_DAY`, `PICK_METHOD`, `PICKED_SHIPMENTS`, `PICKED_UNITS`, `SHIPMENT_SHARE`,
`UNIT_SHARE`, `POWER_BI_PICK_ROWS`, `_LOADED_AT`. Shipments and units come from
the OrderPicked scans. A shipment gets the first method that holds:

| `PICK_METHOD` | Rule |
|---|---|
| `cluster_pick` | Power BI pick rows that day, most of them ClusterPick |
| `single_order_pick` | Power BI pick rows that day, most of them SingleOrderPick |
| `singles_list` | no Power BI pick row that day, but a scan with a `PICK_TRIP_ID` |
| `power_bi_earlier_day` | its Power BI pick rows are on an earlier day: a later pick of the same order |
| `power_bi_later_day` | its Power BI pick rows are on a later day: the first pick of an order picked again, mostly after an exception |
| `no_shipment_record` | shipment-flow scans (reference type `shipmentRef`) and no row in `SHIPBOB_SHIPMENTS`: value-added service (VAS) orders such as kitting, and a few B2B orders |
| `unexplained` | none of the above |

`no_shipment_record` stands in for the VAS orders. The VAS flag is the
`OrderCategory` column of Power BI `All Orders`, which is not ingested. From
30 Oct to 4 Dec 2026 every VAS order fell in `no_shipment_record`, and VAS
orders were 76% of its shipments and 96% of its units.

---

### `RAW_SHIPBOB.SHIPBOB_RAW_WRO_STOW_TAGS` / `RAW_SHIPBOB.SHIPBOB_WRO_STOW_TAGS`

From the stow-tags branch of `shipbob_ingest_inventory_daily_snapshot` (Power BI
`WRO Detail`). One row per stow tag stowed at MDW-12 (FC 289): when the tag was
last stowed and which associate stowed it. The raw table keeps every source
row, including the copies Power BI returns for a tag. The typed table keeps one
row per `STOW_TAG_ID`, the latest stow. A run replaces whole `STOW_DATE` days
(the Elwood-local date of `StowedTimestamp`). Off production: the same names in
`ETL_DATASCIENCE`. Details:
`docs/reference/shipbob-ingest-inventory-daily-snapshot-dag.md`.

The raw table holds `STOW_DATE`, `STOW_TAG_ID`, `INVENTORY_ID`, `RAW_PAYLOAD`
(the 11 projected source columns) and `_LOADED_AT`. The typed table adds
`STOWED_AT_LOCAL`, `STOW_TAG_BARCODE`, `WRO_ID`, `BOX_ID`, `QUANTITY`,
`ORIGIN_FULFILLMENT_CENTER_ID`, `STOW_FULFILLMENT_CENTER_ID`,
`STOWER_EMPLOYEE_ID` and `STOW_TAG_CREATED_AT_LOCAL`.

- `STOW_TAG_ID` is Power BI `ShelfId`. It equals `originatingShelfId` in
  `ADDITIONAL_REFERENCE_JSON` of the ReceivingStow scans in
  `SHIPBOB_INVENTORY_HISTORY_EVENTS`. `STOW_TAG_BARCODE` is the printed
  `RCV_...` value.
- `WRO_ID` and `BOX_ID` join to `SHIPBOB_WAREHOUSE_RECEIVING_ORDERS` and
  `SHIPBOB_WAREHOUSE_RECEIVING_ORDER_BOXES`.
- `STOWED_AT_LOCAL` and `STOW_TAG_CREATED_AT_LOCAL` are the Central wall clock,
  not UTC. `STOWED_AT_LOCAL` is the tag's last stow and moves when the tag is
  stowed again.
- `ORIGIN_FULFILLMENT_CENTER_ID` is the building that received the box. It is a
  receiving hub when the hub sent the tag on to MDW-12.
- `STOWER_EMPLOYEE_ID` is the SHA-256 hex of ShipBob's numeric worker id. The
  raw payload already contains the hash in `stoweduserid`. It uses the same rule
  as `SHIPBOB_PICK_ROWS.EMPLOYEE_ID`, so the two join. The hash is stable for
  grouping by associate and does not join directly to the plain id. A null or
  blank source id stays null.
- No name, driver name or tracking URL of `WRO Detail` is read or stored.
