# How to test

## Test targets

Unit tests cover the parsers, collapser, column resolver, shipment resolver, move decider and reporter:

```bash
bazel test --config=remote_cache \
  //shipping/src/test/kotlin/com/faire/shipping/dtf_invoices/...
```

Component tests cover the service, fetcher, cost writer, stored entity and its event, plus the orders-side
consumer. Integration tests run the real task and job against S3 and the databases. The `dtf_invoices`
integration package has two targets: the MySQL-mode per-file target runs the parse-and-log test, and the
CockroachDB twin `shipping_dtf_invoices_task_integration_test_crdb` runs the write-path test, because the costs
table exists only in CockroachDB. On a Linux or cloud agent:

```bash
bazel test --config=faire_remote_executor \
  //shipping/src/componentTest/kotlin/com/faire/shipping/dtf_invoices/... \
  //shipping/src/componentTest/kotlin/com/faire/shipping/persistence/queries:shipping_shipment_queries_test \
  //shipping/src/integrationTest/kotlin/com/faire/shipping/dtf_invoices/...
bazel test --config=faire_remote_executor \
  //backend/backend-orders/backend-orders-shipments/src/componentTest/kotlin/com/faire/orders/shipments/... \
  --test_filter=com.faire.orders.shipments.ReplicatedDtfInvoiceTrackingCodeCostEventConsumerTest
```

On a laptop replace `--config=faire_remote_executor` with `--config=remote_cache --local_test_jobs=1`.

## Exercising the pipeline end to end

There is no endpoint or UI. Exercise the pipeline the way `DtfInvoiceCostPersistenceTaskTest` and
`DtfInvoiceIngestionTaskTest` do: a `@MiskTest(startService = true)` test on `TestShippingAppModule` in the
shipping integration-test package. Every feed's mode defaults to `ENABLED` in tests, except `DHL_SFTP`, which
defaults to `SKIPPED`.

Precondition: the fixture `dtf_invoices/fedex_us_ca_invoices.csv` in the shipping test resources. Its
parseable rows are four FedEx charges on account `208232737`, one of them tracking code `875384370473` on
invoice `260276142` for 70.51 USD; one further row is malformed and rejects.

1. Seed a shipment with `DbShippingShipment.Factory.create`: tracking code `875384370473`, provider `FEDEX`,
   fulfillment method `SHIP_WITH_FAIRE`, tracking code updated now.
2. Put the fixture in bucket `shipping-carrier-dtf-invoices` at key
   `files/invoices/csvs/fedex/us_cad/fedex.csv` with `TypeSafeBucketS3Client.put`.
3. Run `TestTaskRunner.runTask<DtfInvoiceIngestionTask>()`, then
   `TestJobPublisher.processJobsOfType<DtfInvoiceFeedIngestionJob>()`.
4. Expect, read through the `@CrdbReadWrite` transactor with
   `DtfInvoiceTrackingCodeCostQueries.findByShipmentTokens`: one cost for the seeded shipment with
   `netChargeAmountMinor` 7051, carrier `FEDEX`, carrier invoice id `260276142`. Expect one
   `DtfInvoiceTrackingCodeCostEvent`, `faire.shipping.dtf_invoice_feed.run{outcome:OK}` once per feed
   except `DHL_SFTP`, which records `SKIPPED_DISABLED`, four `Parsed DTF carrier invoice charge` lines,
   `charge.amount{currency:USD}` with a maximum of 7051 and a minimum of 2000, and the FedEx object counted
   `RETAINED` with reason
   `REJECTED_ROWS`: the malformed row holds it in place, and the three charges with no seeded shipment are
   counted `NO_MATCHING_SHIPMENT`.
5. Run step 3 again. Expect no new cost, `cost.written{outcome:SKIPPED_DUPLICATE_CHARGE}` of 1, and no second
   event.

Negative cases, each from the same setup:

- `DTF_CARRIER_INVOICE_FEED_MODES` written with `FEDEX_US_CA` as `PARSE_ONLY` (covered by
  `DtfInvoiceFeedIngestionJobHandlerTest` and `DtfInvoiceIngestionServiceTest`): the four charges still parse
  and log, but no shipment is looked up, no cost is written, `charge.unresolved_shipment` records nothing and
  the FedEx object is counted `RETAINED` with reason `REJECTED_ROWS` (its malformed row) and stays under the
  feed prefix, even once it is older than the retry window. Without the malformed row the reason is
  `PERSISTENCE_DISABLED`.
- `DTF_CARRIER_INVOICE_FEED_MODES` written with `FEDEX_US_CA` as `SKIPPED`, or without it: nothing under the
  FedEx prefix is read, and `dtf_invoice_feed.run` records `SKIPPED_DISABLED` for FedEx with `mode:SKIPPED`,
  or `mode:DTF_INVOICE_FEED_MODE_UNKNOWN` when FedEx is missing, while the other feeds run as usual.
- `DTF_CARRIER_INVOICE_FEED_MODES` written with both `DHL_DUTY_INVOICES` and `DHL_SFTP` as `ENABLED` (covered by
  `DtfInvoiceFeedModeResolverTest`): neither DHL prefix is read, both record `SKIPPED_DISABLED` with
  `mode:DTF_INVOICE_FEED_MODE_UNKNOWN` and a warning, and FedEx and UPS run as usual.
- Shipment seeded with provider `UPS`, or with a fulfillment method other than `SHIP_WITH_FAIRE`: no cost, and
  `charge.unresolved_shipment` records `MATCHED_UNEXPECTED_CARRIER` or `MATCHED_NON_SWF`.
- A file whose first row renames a header: `object.processed{outcome:UNRECOGNIZED_LAYOUT}`, a warning whose
  `mismatches` include `0:Bill to Account Number`, and none of the row's cell values in the log.
- A file whose rows bill an account other than `208232737`: every row is `SKIPPED_ACCOUNT_NOT_ALLOWED`, the
  info line names the observed account, and the object moves to `processed/` with zero charges.
