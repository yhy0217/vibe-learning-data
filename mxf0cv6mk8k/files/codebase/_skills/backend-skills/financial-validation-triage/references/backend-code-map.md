# Backend Code Map

Where financial events and financial invoices are produced/consumed, and where existing
backfills live, in the backend repo. Paths verified against the checked-out repo — re-grep before
trusting blindly, this code moves.

## Financial events

- `payments/src/main/kotlin/com/faire/payments/financial_events/` — core model
  (`DbFinancialEvent`, `FinancialEvent`), `actions/` (service actions for CRUD), `backfills/`
  (event-shape/metadata backfills, not order-specific).
- `backend/backend-orders/src/main/kotlin/com/faire/brand_orders/financial_events/` — where most
  brand-order-triggered events are actually emitted. Key files by symptom:
  - `FinancialEventOrderEventListener.kt` — listens for brand-order state transitions and decides
    which event(s) to publish. **First place to check for a "missing event" on a brand order** —
    look for a state transition or order type the listener doesn't handle.
  - `RetailerBrandOrderFinancialEventPublisher.kt` / `BrandBrandOrderFinancialEventPublisher.kt` —
    retailer-side vs. brand-side event publishing (matches the `retailer_brand_order` /
    `brand_brand_order` event groups in `FINANCIAL_EVENT_STRUCTURED_CONFIG`).
  - `RetailerBrandOrderActionFinancialEventPublisher.kt`,
    `BrandOrderFinancialEventActionHandler.kt` — action-triggered publishing (e.g. issue reports,
    admin actions).
  - `IssueReportFinancialEventPublisher.kt` — emits `RETAILER_ISSUE_REPORT_APPROVED` /
    `BRAND_ISSUE_REPORT_APPROVED` (relevant to the `issue_reports` validator pod).
  - `RealReturnFinancialEventPublisher.kt` — return-order events (`returns` pod).
  - `RealCommissionUpdateFinancialEventBuilder.kt`, `RealPayoutTermUpdatedFinancialEventBuilder.kt`,
    `RealShippingCostUpdatedFinancialEventBuilder.kt`, `RealFairePayBrandOrderFinancialEventPublisher.kt`,
    `RealRetailerReceiptBackedFinancialEventBuilder.kt` — amount-calculation builders; an
    **amount-mismatch** (not missing-event) symptom usually traces here.
  - `ReceiptItemToFinancialEventItemConverter.kt`, `ModifiedFinancialEventItemGenerator.kt` — line
    -item-level construction (relevant to shipping/tax item mismatches).
  - `RealAdminFinancialEventPublisher.kt` — manual/admin-triggered events; a duplicate-event
    symptom sometimes traces to an admin action re-publishing on top of an automatic one.
  - Existing backfills to check before writing a new one — these sit **directly in this package,
    not in a `backfills/` subdirectory** (unlike the `payments` package above):
    `BrandOrderShippedFinancialEventBackfill.kt`.
    Completed backfills get deleted, so list the
    package (`*Backfill*`) rather than trusting these names.
- `payments/payments-client/` — `FakeFinancialEventServiceClient` for tracing consumer contracts
  in tests if you need to see how another service calls into this.

## Financial invoices

- `core/core-financial-invoices/` — shared DTOs (`FinancialInvoiceDto`, `FinancialInvoiceItemDto`,
  `FinancialInvoiceType`, `FinancialInvoiceItemType`).
- `payments/src/main/kotlin/com/faire/payments/financial_invoices/` — `FinancialInvoiceService.kt`,
  `FinancialInvoiceValidator.kt` (in-process validation on write, distinct from the Snowflake
  validators), `FinancialInvoiceQueries.kt`, `backfills/DeleteFinancialInvoicesBackfill.kt`.
- `backend/backend-orders/src/main/kotlin/com/faire/brand_orders/financial_invoices/` — where
  brand-order invoices are generated and published:
  - `BrandOrderPayoutFinancialInvoiceGenerator.kt` / `RetailerBrandOrderFinancialInvoiceGenerator.kt`
    — construct invoice amounts; check these for a `financial_invoice` pod amount mismatch.
  - `PayoutReceiptToFinancialInvoiceItemAdapter.kt` / `ReceiptToFinancialInvoiceItemAdapter.kt` —
    line-item adaptation (shipping/tax item mismatches trace here).
  - `BrandOrderFinancialInvoicePublisher.kt`, `PublishFinancialInvoiceJobHandler.kt`,
    `OrderFinancialChangeJobHandler.kt`, `RealOrderFinancialChangePublisher.kt` — publishing
    pipeline; a missing-invoice symptom (no counterpart on the invoice side) traces here.
  - `FinancialInvoiceCurrencyConverter.kt` — check first for cross-currency amount mismatches.
  - `validation/FinancialInvoiceComparer.kt`,
    `validation/ValidateBrandPayoutFinancialInvoiceJobHandler.kt`,
    `validation/ValidateRetailerBrandOrderFinancialInvoiceJobHandler.kt` — **this is the
    backend's own in-process analog of the Snowflake `financial_invoice` pod validators.** If
    these job handlers exist and should have caught the mismatch already, check whether they ran
    for the affected order, and whether their tolerance/logic diverges from the Snowflake
    validator's (a mismatch the Snowflake validator catches but the backend comparer doesn't is
    itself worth flagging as a gap).

## Backfill conventions

- Existing DB-driven backfills above are the pattern to imitate: `@Singleton`,
  `@TagProductArea(...)`, `@NotifyAfter("<date>")` or `@NeverNotify`, registered via Guice
  `install(...)` in the owning module.
- `.agents/skills/s3-backfill/SKILL.md` — only for `S3FileLinesBackfill`-driven backfills fed by a
  pre-generated CSV; not the right fit for a generic DB-driven one-off fix.
- `.agents/skills/remove-backfill/SKILL.md` — mechanical cleanup once a backfill has run and is no
  longer needed.
- This skill only _proposes_ which backfill to reuse/extend — never write, register, or run one
  without the user confirming after reading the triage report.
