---
name: dtf-carrier-invoice-ingestion
description: >-
  Behavior guide for Streamlined DTF carrier invoice ingestion: the hourly shipping-service job that
  reads DHL, FedEx and UPS duty invoice CSVs from S3, stores one carrier cost per Ship With Faire
  shipment and replicates it to the orders service for upfront DTF reconciliation. Use when changing
  the ingestion task, job or service, a `DtfInvoiceFeed`, `DtfInvoiceFormat` or carrier row parser,
  how charges are collapsed, resolved to a shipment, stored (`DbDtfInvoiceTrackingCodeCost`) or moved
  in S3, the `DtfInvoiceTrackingCodeCostEvent` and its orders-side mirror and consumer, `StreamlinedDtfSetting`,
  or which `DtfBillingAccount`s are ingested. Label purchase and shipment tracking are the
  `brand-order-shipping` guide; what `DtfReconciliationJob` does once published is the orders service.
metadata:
  product_area: DUTIES
  spec_kind: feature-guide
paths:
  - "shipping/src/main/kotlin/com/faire/shipping/dtf_invoices/**"
  - "shipping/src/test/kotlin/com/faire/shipping/dtf_invoices/**"
  - "shipping/src/componentTest/kotlin/com/faire/shipping/dtf_invoices/**"
  - "shipping/src/testFixtures/kotlin/com/faire/shipping/dtf_invoices/**"
  - "shipping/src/integrationTest/kotlin/com/faire/shipping/dtf_invoices/**"
  - "shipping/src/testFixtures/resources/dtf_invoices/**"
  - "shipping/src/main/kotlin/com/faire/shipping/persistence/queries/ShippingShipmentQueries.kt"
  - "shipping/src/main/kotlin/com/faire/shipping/persistence/queries/ShipmentTrackingCodeMatch.kt"
  - "shipping/src/main/kotlin/com/faire/shipping/persistence/queries/ShipmentTrackingCodeMatchRow.kt"
  - "shipping/src/componentTest/kotlin/com/faire/shipping/persistence/queries/ShippingShipmentQueriesTest.kt"
  - "shipping/shipping-settings/src/main/kotlin/com/faire/settings/StreamlinedDtfSetting.kt"
  - "shipping/shipping-settings/src/settingsValues/kotlin/com/faire/settings/StreamlinedDtfSettingConfigurationModule.kt"
  - "shipping/shipping-settings/src/main/kotlin/com/faire/settings/DtfBillingAccount.kt"
  - "shipping/shipping-settings/src/main/kotlin/com/faire/settings/ShippingShipmentSetting.kt"
  - "events/events-shipping/src/main/kotlin/com/faire/shipments/DtfInvoiceTrackingCodeCostEvent.kt"
  - "events/events-shipping/src/main/kotlin/com/faire/shipments/DtfInvoiceCostBreakdownTotals.kt"
  - "backend/backend-orders/backend-orders-persistence/src/main/kotlin/com/faire/orders/shipments/DbBackendDtfInvoiceTrackingCodeCost.kt"
  - "backend/backend-orders/backend-orders-persistence/src/main/kotlin/com/faire/orders/shipments/BackendDtfInvoiceTrackingCodeCostQueries.kt"
  - "backend/backend-orders/backend-orders-shipments/src/main/kotlin/com/faire/orders/shipments/ReplicatedDtfInvoiceTrackingCodeCostEventConsumer.kt"
  - "backend/backend-orders/backend-orders-shipments/src/componentTest/kotlin/com/faire/orders/shipments/ReplicatedDtfInvoiceTrackingCodeCostEventConsumerTest.kt"
---

# Streamlined DTF carrier invoice ingestion

## Feature summary

When Faire buys an international Ship With Faire label, the carrier bills the duties, taxes and fees
(DTF) to Faire's DDU account and later invoices them as CSV files. This pipeline, in the shipping
service, turns those DHL, FedEx and UPS invoices into one carrier cost per shipment and replicates each
cost to the orders service, which reconciles it against the DTF the retailer was charged upfront.
Nothing here is user-facing.

## Scope and boundaries

This guide owns everything between an invoice file landing under a feed's S3 prefix and a
`DtfReconciliationJob` being published in the orders service: the hourly task and per-feed job, S3
listing and moves, CSV parsing, the DDU account allowlist, collapsing rows into charges, resolving a
charge to a shipment, the one-cost-per-shipment store, the replication event, and the orders-side
mirror table.

- **Upfront DTF reconciliation** (what the job does with a mirrored cost: eligibility, charging or
  refunding the retailer, manual reconciliation, retries) is the orders service's
  `DtfReconciliationJob` handler. No guide owns it today; the job and its skip reasons document the
  contract.
- **Buying the label and billing DTF to Faire** (`DTF_BILLING_ACCOUNTS_BY_DESTINATION`, EasyPost duty
  payment), shipment creation and tracking-code maintenance are the `brand-order-shipping` guide.
  Ingestion only reads `shipments`.
- **Delivering invoice files into the bucket** is the carriers' side and is not in this repo.
- `DtfBillingAccount` is the one list of Faire's DTF billing accounts. Labels bill only to accounts on it,
  chosen per destination by `DTF_BILLING_ACCOUNTS_BY_DESTINATION`, and ingestion keeps rows billed to any
  account on it, so invoices for an account keep being ingested after labels stop billing to it.

## Terminology

- **Feed**: one delivery path for carrier invoices: an S3 prefix and the invoice format it delivers.
  `DtfInvoiceFeed` has `DHL_DUTY_INVOICES`, `DHL_SFTP`, `FEDEX_US_CA` and `UPS_EDI`. `DHL_SFTP` is DHL's SFTP
  delivery of the same duty invoices under its own prefix.
- **Invoice format**: how a carrier's invoices are read (`DtfInvoiceFormat`), and everything about them that does
  not depend on how they arrive: the carrier, the row parser, which carriers' shipments a charge may match, the
  multiple-match policy, and the DTF billing accounts whose rows are kept. Feeds that deliver the same invoices by
  different paths share a format, as both DHL feeds share the `DHL` format; a carrier can also have several
  formats. Feeds of one format are taken to deliver the same invoices, so at most one may be enabled, and switching
  paths means setting the old feed to parse only or skipped as the new one is enabled.
- **Mode**: how much of the pipeline runs for a feed, from `DTF_CARRIER_INVOICE_FEED_MODES`: **skipped**
  (nothing is read), **parse only** (read and reported, nothing stored or moved) or **enabled**. A feed
  missing from the setting is skipped, with a warning, as is every enabled feed whose invoice format has another
  enabled feed; skip a feed on purpose by setting it to skipped.
- **Object**: one CSV file under a feed's prefix. It is **unprocessed** until it sits under the feed's
  `processed/` or `failed/` subfolder; where the file sits is its processing state.
- **Row** outcomes: **parsed**, **skipped** (an intentional non-charge: non-shipment line type, no
  amount due, account missing or not allowlisted) or **rejected** (its invoice number, tracking code, invoice
  date, currency or net charge amount is blank or malformed; discards its charge). Charge components are
  optional breakdown information and never reject a row.
- **Charge**: the rows of one object sharing `(carrierInvoiceId, trackingCode)`, collapsed into one
  minor-unit amount. A charge is **resolved** when it maps to exactly the shipment it bills, else
  **unresolved** under one reason.
- **Charge component**: one of the individual amounts a carrier itemizes a charge into on its rows, such as a
  duty, a tax or a fee, read from the carrier's **charge columns** for every feed that is not skipped. A charge's
  net amount is its total; its components only explain it, so a component that cannot be read is **malformed**
  and never rejects its row.
- **Breakdown**: a charge's duty, tax and fee totals, for reporting only, summed from the charge components on
  its rows, each classified by the carrier's mapping. Fees the mapping marks as **disbursement fees** count toward
  the fee total and are also totalled on their own. It follows the feed's mode: a parse-only feed **parses**
  breakdowns, and an enabled feed also **stores** a complete breakdown's totals and **charge details** with its
  cost. It is **complete**, **unclassified** (a non-zero component is
  unknown), a **mismatch** (the components do not add up to the charge) or **malformed** (a component on one of
  its rows has a blank or invalid amount). A complete breakdown's charge details are its duty, tax and fee lines:
  each category lists each distinct code and name once, in invoice order, and sums to that category's total. The
  breakdown never rejects a row, but on an enabled feed a charge whose breakdown is incomplete is not stored and
  holds its file, like a discarded charge, until the gap (usually an unmapped charge code) is fixed. A charge
  column header that does not match, checked for every feed that is not skipped, also holds the file.
- **Cost**: the stored row attributing a charge to a shipment (`DbDtfInvoiceTrackingCodeCost`). At most
  one per shipment; the first charge seen wins. It carries its charge's duty, tax, fee and disbursement fee
  totals, and has charge details, only when its breakdown was complete when it was stored; a cost stored before
  breakdowns were stored has none, and one stored before duty and tax lines were stored has fee lines only. The
  orders service keeps a **mirror** of each cost, totals included.
- **DDU account**: the Faire billing account a carrier invoices; the **allowlist** is every
  `DtfBillingAccount` of the invoicing carrier.

## Key behaviours and flows

1. **Hourly task.** On the hour (Pacific) the worker leader runs `DtfInvoiceIngestionTask`, which
   publishes one `DtfInvoiceFeedIngestionJob` per feed, whatever the feeds' modes.
2. **Per-feed job.** The handler reads the feed's mode once for the run, so a mode change applies from the
   feed's next run and a run in progress finishes as it started. A skipped feed records
   `SKIPPED_DISABLED` and reads nothing. Otherwise it takes a per-feed lock (another holder means
   `SKIPPED_LOCKED`), then lists the prefix minus directory keys, zero-byte objects and `processed/`
   or `failed/` keys, with no lookback and no cap: moving objects out is what bounds a run. A listing
   failure records `LIST_FAILED` and leaves the other feeds untouched. A run that throws records
   `FAILED` and is not retried by the queue; the next hour is the retry.
3. **One object at a time.** Fetch rows, assert the header for carriers that declare one (UPS declares
   none, so its first row is data), parse each row with the carrier's parser, collapse rows into
   charges. A fetch or parse failure, or an unrecognized layout, is recorded against that object, which
   stays in place, and the feed carries on. The header check also covers
   the carrier's charge columns, each parsed row carries its charge components, and each charge is broken
   down; a charge column header that does not match is handled like any other, and a malformed charge component
   makes its charge's breakdown malformed.
4. **Resolve and store.** While the feed is parse only this step is skipped whole: nothing is looked up
   or written and the object is retained however old it is, as `REJECTED_ROWS`, `DISCARDED_CHARGES` or
   `INCOMPLETE_BREAKDOWNS` when it has a parsing gap and as `PERSISTENCE_DISABLED` otherwise, until the
   first run after the feed is enabled (which applies step 5's retry window to the object's real age).
   Setting every feed to parse only is how all cost storage is stopped. Otherwise
   tracking codes are looked up in `shipments` over the last six months,
   narrowed to the invoicing carrier, then to Ship With Faire, then by the format's policy: FedEx and
   UPS need a unique match, DHL takes the most recent because every parcel of a multi-parcel shipment
   shares a code. A charge whose breakdown is incomplete is never written. Resolved charges are inserted if
   the shipment has no cost yet, with their breakdown's totals and charge details when the breakdown is
   complete; everything else is counted, not written.
5. **Move or retain.** An object whose costs were written with no rejected rows, no discarded charges,
   no incomplete breakdowns and no unresolved charges moves to `processed/`. Rejected, discarded or an
   incomplete breakdown means a parsing gap: it stays until a fix ships (for an unmapped charge code, a
   mapping in the carrier's `DtfInvoiceChargeCategoryMapping`). Unresolved charges keep it in place until it is older than
   `DTF_CARRIER_INVOICE_RETRY_WINDOW_HOURS`, then it moves to `failed/` and those charges are lost
   unless someone moves the file back.
6. **Replicate.** Each inserted cost publishes a `DtfInvoiceTrackingCodeCostEvent`. The orders consumer
   writes the mirror row and publishes one `DtfReconciliationJob` per row. Re-reading an object inserts
   nothing, so it publishes nothing.

## Where to work

| Change                                            | Where                                                                                                                                                                                   |
| ------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Schedule, queue                                   | `DtfInvoiceIngestionTask`, `ShippingDtfInvoicesTasksModule`, `ShippingDtfInvoicesJobsModule`                                                                                            |
| A feed's mode                                     | `DtfInvoiceFeedModeResolver` reading `DTF_CARRIER_INVOICE_FEED_MODES`; the job handler skips or passes `persistCosts` on                                                                |
| One feed's run, lock, metrics and logs            | `DtfInvoiceFeedIngestionJobHandler`, `DtfInvoiceFeedReporter`                                                                                                                           |
| Listing, reading, moving S3 objects               | `DtfInvoiceCsvFetcher`, the only S3 touchpoint; it knows nothing about columns or carriers                                                                                              |
| A new delivery path for existing invoices         | A `DtfInvoiceFeed` with its prefix, pointing at the existing `DtfInvoiceFormat`; `DtfInvoiceFeedModeResolver` enforces one `ENABLED` feed per format                                    |
| A new carrier or invoice format                   | A `DtfInvoiceFormat` with its `DtfInvoiceRowParser`, matchable carriers and match policy, plus a feed for its prefix                                                                    |
| Row filter, amount grammar, account normalization | That carrier's `*InvoiceCsvRowParser`; shared field rules in `DtfInvoiceRequiredFields`                                                                                                 |
| Header assertion                                  | `DtfInvoiceColumnResolver`                                                                                                                                                              |
| A feed's charge breakdown                         | `DtfInvoiceFeedIngestionJobHandler`, from the feed mode: `PARSE_ONLY` parses, `ENABLED` also stores                                                                                     |
| Charge columns, components and breakdown          | The parser's `chargeColumnLayout` and `parseRow`, `DtfInvoiceColumnResolver`, `DtfInvoiceChargeBreakdownCalculator`                                                                     |
| A carrier's duty, tax, fee and disbursement codes | The `DtfInvoiceChargeCategoryMapping` in that carrier's `*InvoiceCsvRowParser`; a key it does not list is unknown                                                                       |
| Grain checks and discard reasons                  | `DtfInvoiceChargeCollapser`                                                                                                                                                             |
| Which accounts are ingested                       | `DtfInvoiceFormat.dtfBillingAccountNumbers`, from `DtfBillingAccount`                                                                                                                   |
| Shipment matching                                 | `ShippingShipmentQueries.findShipmentTokensByNormalizedTrackingCodes` (direct CockroachDB replica query via `DtfInvoiceIngestionService`) and `DtfInvoiceShipmentResolver` (the policy) |
| First-wins cost write                             | `DtfInvoiceTrackingCodeCostWriter`, `DtfInvoiceTrackingCodeCostQueries`                                                                                                                 |
| Retain, `processed/` or `failed/`                 | `DtfInvoiceMoveDecider`                                                                                                                                                                 |
| Replication contract                              | `DbDtfInvoiceTrackingCodeCost.getEvent`, `DtfInvoiceTrackingCodeCostEvent`, `DbBackendDtfInvoiceTrackingCodeCost`                                                                       |
| What a mirrored cost triggers                     | `ReplicatedDtfInvoiceTrackingCodeCostEventConsumer`; its job handler belongs to the orders service                                                                                      |

## References

- [Product requirements](references/product-requirements.ears): the invariants and failure behaviour, in
  EARS notation.
- [Technical details](references/technical-details.md): data and state, integrations, settings,
  conventions and pitfalls.
- [Observability](references/observability.md): what each metric and log line means.
- [How to test](references/how-to-test.md): test targets and an end-to-end exercise with its negative
  cases.
