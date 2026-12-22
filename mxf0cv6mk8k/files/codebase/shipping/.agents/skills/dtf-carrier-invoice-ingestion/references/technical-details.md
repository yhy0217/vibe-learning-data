# Technical details

## Data and state

- **Source of truth** is the shipping service's `dtf_invoice_tracking_code_costs` table in CockroachDB
  (`DbDtfInvoiceTrackingCodeCost`): one row per shipment, enforced by a unique `shipment_token`. Ingestion
  only inserts. A cost is never updated or deleted, so it is stable from the moment it exists. The table
  exists only in CockroachDB and is not a migrating table.
- **Breakdown totals** (`duties_amount_minor`, `taxes_amount_minor`, `fees_amount_minor`,
  `disbursement_fees_amount_minor`) are stored with a cost, in the invoice currency's minor units, only when the
  feed is `ENABLED` and the charge's breakdown is complete. Otherwise all four are empty, never just some.
  `disbursement_fees_amount_minor` is the part of `fees_amount_minor` from fees the carrier's mapping classifies as
  `Fee.Disbursement`, and is 0 when the charge has none. A cost is never updated, so one stored before
  breakdowns were stored stays empty. The cost event carries all four as one `breakdownTotals`
  (`DtfInvoiceCostBreakdownTotals`), which is empty exactly when they are, and the orders mirror stores them in
  the same four columns.
- **Charge details** are stored in `dtf_invoice_tracking_code_cost_charge_details`
  (`DbDtfInvoiceTrackingCodeCostChargeDetails`), one row per cost keyed by its token with no foreign key, in the
  same insert as the cost and exactly when its totals are. `charge_details` is JSON written by the shared Gson:
  `{"fees": [...], "duties": [...], "taxes": [...]}`, each entry `{"code", "name", "amount_minor"}`. Each list has
  one entry per distinct code and name of its category in invoice order, with `$0` lines kept and `code` left out
  when the carrier gives none (every FedEx line), and sums to `fees_amount_minor`, `duties_amount_minor` or
  `taxes_amount_minor`. Like the totals, a row is never updated, so a row stored before duty and tax lines were
  stored has only `fees`; it reads back with empty `duties` and `taxes`, and lakehouse readers should treat a
  missing key as an empty list. Add a key only with a default, because the shared Gson leaves a missing field
  `null` unless every field of `DtfInvoiceCostChargeDetails` has one. Neither the cost event nor the orders mirror
  carries the details.
- **A cost keeps the carrier's values as sent.** Invoice id, tracking code (reduced to its alphanumeric
  characters) and account number are stored raw, and the amount is stored in the invoice currency's minor
  units. Normalization exists for comparison only.
- **Derived state** is the orders service's MySQL mirror of the same table
  (`DbBackendDtfInvoiceTrackingCodeCost`), filled only by the replication consumer and carrying the same
  unique `shipment_token`. Shipping never reads the mirror; the orders service never writes the source. The
  mirror exists so reconciliation can join a cost to a brand order without crossing the service boundary.
- **An object's state is its S3 key.** Under the feed prefix it is unprocessed and read every run; under
  `processed/` every charge was stored or intentionally skipped; under `failed/` unresolved charges were
  given up on. Moving a file back under the feed prefix replays it on the next run, which is safe because a
  re-read changes no stored cost. The bucket expires objects after 90 days, so a charge that never resolves
  before then is lost.

## Integrations and side effects

- **S3** bucket `shipping-carrier-dtf-invoices`: the pipeline lists a feed's prefix, reads each object and
  moves objects by copy then delete. An unreadable object, or a non-empty object that yields no rows, is a
  fetch failure; a header-only file parses to zero charges.
- **`shipments`**: `DtfInvoiceIngestionService` looks tracking codes up directly in CockroachDB `shipments`
  through `ShippingShipmentQueries.findShipmentTokensByNormalizedTrackingCodes` on the `@CrdbReadWrite`
  transactor's replica, only among shipments created or re-tracked in the last six months because carriers
  recycle tracking codes. Every match comes back with its carrier and fulfillment method so the resolver can
  decide and count the reason.
- **Job queue** `dtf-carrier-invoice-feed-ingestions`: one job per feed per hour. A per-feed lock keeps two
  runs of the same feed from overlapping, and a run that throws is aborted rather than retried so that the
  objects it already counted are not reported twice.
- **Replication**: every inserted cost publishes a `DtfInvoiceTrackingCodeCostEvent` on the
  `dtf_invoice_tracking_code_cost_events` stream. Shipping never consumes it. The event carries the feed by
  name and the invoice date as an ISO-8601 string, so the orders service depends on none of shipping's
  types. To republish costs the mirror missed, run the shared `ExposedPublishableEntityBackfill` from
  Backfila against the cost entity.
- **Orders consumer** `ReplicatedDtfInvoiceTrackingCodeCostEventConsumer`: writes the mirror row and
  publishes one `DtfReconciliationJob` per row in the batch, nothing else. Its handler reconciles a brand
  order at most once per invoice, so a republished event is safe.

## Settings, flags, and overrides

| Setting                                  | Kind                                                          | Code default                                               | Configured                                                                                                                                     | Effect                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| ---------------------------------------- | ------------------------------------------------------------- | ---------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `DTF_CARRIER_INVOICE_FEED_MODES`         | configuration, `Map<DtfInvoiceFeed name, DtfInvoiceFeedMode>` | every feed `ENABLED` except `DHL_SFTP`, which is `SKIPPED` | the code default in staging and prerelease; in production `DHL_DUTY_INVOICES`, `FEDEX_US_CA` and `UPS_EDI` `ENABLED`, and `DHL_SFTP` `SKIPPED` | `SKIPPED`: the run reads nothing and records `SKIPPED_DISABLED`; objects stay under the prefix and keep aging, as under `PARSE_ONLY`. `PARSE_ONLY`: every object is still listed, fetched and parsed and its rows, charges and breakdowns reported, but no shipment is looked up, no cost is written and no object is moved; parsed objects are retained regardless of age, as `REJECTED_ROWS`, `DISCARDED_CHARGES` or `INCOMPLETE_BREAKDOWNS` when they have a parsing gap and as `PERSISTENCE_DISABLED` otherwise, and stored by the first run after the feed is `ENABLED`. `ENABLED`: costs are stored, each with its charge's breakdown totals and charge details when the breakdown is complete; a charge whose breakdown is incomplete is not stored and its object is retained as `INCOMPLETE_BREAKDOWNS`. A feed that is missing, or whose mode is not recognized, is skipped with a warning and its runs are recorded under mode `DTF_INVOICE_FEED_MODE_UNKNOWN`, and so is every `ENABLED` feed whose invoice format has another `ENABLED` feed; keys that name no feed are warned about too. |
| `DTF_FEDEX_BILLING_CURRENCIES`           | configuration, `Map<account number, ISO 4217 code>`           | empty                                                      | `208232737` (`FEDEX_US`) to `USD` in staging, prerelease and production                                                                        | The currency each FedEx account is billed in. There is no fallback: a FedEx row billed to an allowed account missing here, or with a code that is not a currency, fails its object as `PARSE_FAILED`, and the object is retried every run until the account is added. UPS and DHL ignore it.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| `DTF_CARRIER_INVOICE_RETRY_WINDOW_HOURS` | configuration, `Int`                                          | `24`                                                       | `168` in staging and prerelease; `720` (30 days) in production                                                                                 | How long an object with unresolved charges is re-read, measured from its `lastModified`, before it moves to `failed/`.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |

The account allowlist is not a setting: ingestion keeps rows billed to any `DtfBillingAccount` of the invoicing
carrier, the same list labels bill to through `DTF_BILLING_ACCOUNTS_BY_DESTINATION`.

The task always runs and publishes every feed's job. Resolution order: feed mode (per feed, read once at
the start of the run, which also sets the charge breakdown) → per-feed lock → account allowlist (per row) →
retry window (per object, when deciding the move; never while the feed is `PARSE_ONLY` or `SKIPPED`).

To stop all cost storage while parsing and its alerts keep running, override
`DTF_CARRIER_INVOICE_FEED_MODES` with every feed set to `PARSE_ONLY`. An empty map skips every feed
instead, which also stops parsing. Either takes effect from each feed's next run. A run already in progress
keeps the mode it started with until it has worked through its whole listing, and nothing bounds how long
that takes: the feed lock is refreshed after every object, so a run over a large backlog can outlast the
lock's 30 minutes. Until that run logs its `DTF carrier invoice ingestion feed summary` line, an `ENABLED`
run can still store costs.

To pause one carrier while a parsing problem is fixed, set that carrier's feed to `PARSE_ONLY`. Labels keep
billing to every account, because feed modes affect only ingestion. The feed's objects stay under its prefix,
and the first `ENABLED` run after the fix stores them, which is safe because a shipment's cost is written once.
Every account on that feed waits, not only the broken one. Do not remove the account from `DtfBillingAccount`
instead: its rows would be skipped, and a file mixing accounts would move to `processed/` once the other
accounts' charges are stored, losing that account's charges. Keep the pause well inside the bucket's 90-day
retention, and expect the first `ENABLED` run to move objects older than the retry window to `failed/` if their
charges stay unresolved.

Tests see every feed `ENABLED` except `DHL_SFTP`, which is `SKIPPED`. To exercise another mode, write the
setting in the test method before ingesting:

```kotlin
settingsMutator.writeSingleValue(
    DTF_CARRIER_INVOICE_FEED_MODES,
    mapOf(FEDEX_US_CA.name to DtfInvoiceFeedMode.PARSE_ONLY),
)
```

## Conventions and constraints

- **Metrics and logs have two homes**: the feed reporter (everything per object and per feed) and the
  cost writer (per-charge store decisions). Add a signal in one of those; do not thread counters through
  the pipeline.
- **Labels stay bounded.** Every metric carries `feed` plus an `outcome` or `reason` enum. Tracking codes,
  account numbers, S3 keys and column names go in log metadata, never in a label.
- **Header names are assertions, not lookups.** A carrier either names every column or none; a declared
  name is checked at its declared index and a mismatch fails the whole file. A carrier format change is
  therefore a column-definition change, not a parser rewrite.
- **Each carrier owns its grammar.** Row filter, amount grammar and account-number normalization are per
  carrier; only blank, date, currency and minor-unit conversion rules are shared. Never numeric-cast an
  account number; never default a currency.
- **The charge breakdown is optional and never fails a row.** Each carrier's charge reader parses a row's charge
  components on its own and returns them as `DtfInvoiceRowChargeComponents`, listing any it cannot read in
  `malformedComponents`. It never touches the row's `DtfInvoiceRowFailures`, so the most a charge component can do
  is make the breakdown `MALFORMED_COMPONENT`. Only the fields `parseRow` reads itself (invoice number, tracking code,
  invoice date, currency and net charge amount) can reject a row. New breakdown information belongs in the charge
  reader.
- **Each carrier owns its charge categories.** A parser keys its `DtfInvoiceChargeCategoryMapping` on whatever
  identifies a charge on that carrier's invoices, normalized the way it normalizes its own cells. A key the mapping
  does not list is unknown, so a new carrier code shows up as `UNCLASSIFIED` rather than as a guess.
- **A disbursement fee is a kind of fee.** `DtfInvoiceChargeCategory` is `Duty`, `Tax`, `Unknown` or a `Fee` subtype
  (`Fee.Standard` or `Fee.Disbursement`). Anything that sums or lists fees matches `is Fee`, so a new fee subtype
  never drops out of the fee total; only the disbursement total matches `Fee.Disbursement`.
- **UPS charge components.** UPS declares no charge column headers: each row is one component, keyed by Charge
  Classification Code and Charge Description Code (indexes 43 and 44, trimmed and upper-cased), named by Charge
  Description (index 45), with the row's net amount. The description is only a display name because UPS can
  localize it and a code/description pair is not a stable identifier, so the mapping keys on the two codes alone.
- **FedEx billing currency.** FedEx files do not state the billing currency: `Customs Value Currency Code` and
  `Declared Value Currency Code` describe the goods, so a shipment of goods declared in AUD still bills Faire's US
  account in USD. Every amount on a FedEx row is read in its account's currency from
  `DTF_FEDEX_BILLING_CURRENCIES`. An allowed account with no valid currency there throws, which fails the object as
  `PARSE_FAILED` and leaves it under the prefix to be retried, so a new FedEx account needs its currency added there
  as well as in `DtfBillingAccount`. UPS and DHL read the billing currency from the row.
- **FedEx charge components.** FedEx lists a row's components in pairs of `Tracking ID Charge Description` and
  `Tracking ID Charge Amount` from index 105, the second pair suffixed `_2` and so on. A file carries as many pairs
  as it needs (up to 25 seen), and any count from one resolves. Each pair with a valid amount is a component keyed by
  its description (trimmed, case-insensitive) with no code, and is unknown when the description is blank. A pair
  with a blank or unreadable amount, unless both its cells are blank, is a malformed charge component: the row is
  kept and the pair is not read.
- **DHL charge components.** DHL lists a row's components in nine extra charge slots of seven columns from index 90
  (`XC1 Code`, `XC1 Name`, `XC1 Charge`, `XC1 Tax Code`, `XC1 Tax`, `XC1 Discount`, `XC1 Total`, then `XC2 Code`
  and so on); every slot's Code, Name and Total headers are checked. A slot whose code is blank or `0` is empty.
  Each other slot with a valid Total is a component keyed by its code (trimmed, upper-cased), named by its Name,
  with that Total; a blank or unreadable Total is a malformed charge component, which keeps the row and skips it.
  Regulatory charges (`XK`) are mapped as a fee only until DHL confirms whether they are duty, tax or fee, and
  excise tax (`XS`) as a tax only until DHL confirms whether it is a government tax passed through.
  Regulatory parcel/handling fee (`XM`) is mapped as a fee only until DHL confirms it is not a destination
  government fee passed through. DHL stores breakdowns in production with all three still provisional
  (SHIP-1687, SHIP-1833, SHIP-2231). If DHL puts any of them in another category, a one-off data fix corrects
  the DHL costs already stored, in shipping and in the orders mirror.
- **BlueSierra's DHL decimals (temporary).** BlueSierra, which sends the `DHL_DUTY_INVOICES` files, writes DHL's
  whole numbers as decimals: shipment number `2995848623` arrives as `2995848623.0` and an empty slot's code as
  `0.0`. Reducing `2995848623.0` to alphanumerics would give `29958486230`, which matches no shipment, so the DHL
  parser drops a fraction of only zeros from the shipment number and reads a `0.0` code as `0`. A shipment number
  with any other fraction is not a waybill, so its row is rejected as `INVALID_TRACKING_CODE` rather than rounded.
  DHL's own files use whole numbers and pass through unchanged. This is a workaround, kept in one private object in
  the DHL parser: remove it and `INVALID_TRACKING_CODE` once DHL invoices come only from `DHL_SFTP` (SHIP-490).
- **Normalize for comparison, store raw.** Account numbers are compared trimmed and upper-cased (UPS also
  without leading zeros, so `0000C8347A` matches the configured `C8347A`); tracking codes are compared
  alphanumeric-only so grain keys match the `shipments` lookup. The stored values are the carrier's.
- **The mirror's schema tracks the source**, with `shipment_token` unique on both sides. The consumer does
  not enforce one-per-shipment itself: the unique key is the backstop, and a violation is a shipping-side
  bug that should fail loudly rather than be skipped.
- **Provider first.** A change to the event or its stream lands and deploys in shipping before the orders
  consumer change merges.

## Common pitfalls

- **An object billed entirely to an unknown account is a clean success with zero charges.** Skipped rows do
  not hold an object back, so it moves to `processed/` and its charges leave the feed. The signal is
  `row.processed{outcome:SKIPPED_ACCOUNT_NOT_ALLOWED}` plus the info line naming the observed account
  numbers. If the account is Faire's, add it to `DtfBillingAccount`, deploy shipping and move the file back
  under the feed prefix.
- **Unresolved charges expire.** They are retried only while the object is younger than the retry window,
  then the object moves to `failed/`. Moving it back replays it; after the bucket's 90 days nothing can.
  Keep the window well below that retention, or an unresolvable object is deleted before it reaches
  `failed/`; the move is a copy, so the object's 90 days restart under `failed/`. Watch `faire.shipping.dtf_invoice_charge.unresolved_shipment`.
- **A long stretch of `PARSE_ONLY` or `SKIPPED` collapses the retry window.** Neither mode moves anything, so
  objects keep aging under the feed prefix. The window is measured from an object's `lastModified`, not from its
  first resolution attempt, so after a feed has been `PARSE_ONLY` or `SKIPPED` for longer than the window the
  first `ENABLED` run gives each older object one resolution pass and moves it to `failed/` if charges remain
  unresolved. That matches what the steady state would have done (a later lookup sees every shipment an earlier
  one would have), but it means that first run can produce a burst of `MOVED_TO_FAILED`; review that run's
  warnings and move back any file worth retrying. An object still unprocessed when the bucket's 90-day
  retention expires is lost, whatever the feed's mode.
- **`MATCHED_UNEXPECTED_CARRIER` sustained** means a carrier the feed should match is missing from its
  format's matchable carriers (UPS already covers `UPS`, `UPS_DAP` and `UPS_SUREPOST`). **`MATCHED_NON_SWF`** means
  the carrier is invoicing labels bought outside Ship With Faire, such as third-party billing; those are
  dropped by design.
- **`UNRECOGNIZED_LAYOUT` on every object of a feed** means the carrier changed its header. The objects stay
  in place; fix the column definitions and the next run picks them up. That includes the charge columns: no
  setting turns the breakdown off, so the feed's costs wait for the fix, within the bucket's 90-day retention. The log names
  `index:expectedHeaderName` only, never the cell that failed, because a misaligned column may hold a
  consignee's name or address.
- **An incomplete breakdown holds its cost.** On an `ENABLED` feed a charge whose breakdown is not `COMPLETE`
  (most often a new, unmapped charge code) is not stored, so its order sees no carrier cost and its file is
  retained as `INCOMPLETE_BREAKDOWNS` with no retry window. Map the code (or fix the column) promptly: until a
  later run stores the cost, the orders service treats the order as uninvoiced.
- **Per-charge skips repeat.** `SKIPPED_ALREADY_COSTED` and its warning are emitted on every read of a
  retained object, so alert on non-zero, not on a count. `SKIPPED_DUPLICATE_CHARGE` is the expected steady
  state of a re-read and is counted, never logged.
- **Switching which feed of an invoice format is enabled overlaps briefly.** Set the old feed to `PARSE_ONLY` or
  `SKIPPED` in the same change that enables the new one; enabling both skips both. A run of the old feed already
  in progress still finishes `ENABLED`, so on a large backlog it can overlap the new feed's first run. If both
  then insert a cost for the same shipment at once, the unique `shipment_token` rejects the second: that object
  records `PERSIST_FAILED`, stays in place, and the next run counts the stored cost as a duplicate.
- **Nothing republishes a stored cost.** A re-read issues no update, so a mirror that missed events stays
  behind until the Backfila republish above is run.
