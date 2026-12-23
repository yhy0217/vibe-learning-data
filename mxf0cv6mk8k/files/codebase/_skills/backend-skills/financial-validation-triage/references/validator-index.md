# Validator Index

Every pod under `datascience` repo's `airflow/dags/sql_validation/definitions/financial_events/`
as of this writing. All post to Slack `#pod-value-platform-alerts` unless noted. Re-check the live
`__init__.py` for the pod — this list drifts as validators are added.

Path prefix: `airflow/dags/sql_validation/definitions/financial_events/<pod>/`

| Pod                 | Check (sql file)                                      | Target table                           | Cadence       | Failure semantics                                                                                                                                                                                                                                                |
| ------------------- | ----------------------------------------------------- | -------------------------------------- | ------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `brand_orders`      | `retailer_payment_amount_mismatch.sql`                | `PAYMENTS.PAYMENTS`                    | daily         | `ABS(receipt_total - net_financial_event_amount) > 100` minor units, per brand order (first COMPLETE PULL/RETAILER/INVOICE/AUTO_CHARGED_DUE_INVOICE payment vs. `retailer_brand_order` event group)                                                              |
| `financial_invoice` | `retailer_invoice_event_amount_mismatch.sql`          | `PAYMENTS.FINANCIAL_INVOICES`          | every_4_hours | absolute invoice amount vs. absolute net sum of related financial events, per brand order                                                                                                                                                                        |
| `financial_invoice` | `retailer_invoice_shipping_event_amount_mismatch.sql` | `PAYMENTS.FINANCIAL_INVOICES`          | every_4_hours | absolute invoice **shipping** amount vs. absolute net sum of related `SHIPMENT` financial event items                                                                                                                                                            |
| `financial_invoice` | `retailer_invoice_tax_event_amount_mismatch.sql`      | `PAYMENTS.FINANCIAL_INVOICES`          | every_4_hours | absolute invoice **tax** amount vs. absolute net sum of related `TAX_ITEM` financial event items                                                                                                                                                                 |
| `financial_invoice` | `brand_payout_invoice_event_amount_mismatch.sql`      | `PAYMENTS.FINANCIAL_INVOICES`          | every_4_hours | `ABS(ABS(invoice_amount) - ABS(event_amount)) >= 5` minor units, per brand order (all ACTIVE invoices where `liable_entity_token = brand_token`, PUSH adds / else subtracts, vs. `brand_brand_order` event group); skips orders with any unassessed issue report |
| `issue_reports`     | `issue_reports_missing_approved_event.sql`            | `PRODUCTION.BRAND_ORDER_ISSUE_REPORTS` | daily         | completeness: `COUNT(retailer_fe.id) <> 1 OR COUNT(brand_fe.id) <> 1` for `RETAILER_ISSUE_REPORT_APPROVED` / `BRAND_ISSUE_REPORT_APPROVED`, matched via `SPLIT_PART(idempotence_token, ':', 2) = ir_token`                                                       |
| `returns`           | `return_orders_missing_requested_event.sql`           | `PRODUCTION.RETURN_ORDERS`             | daily         | completeness: missing `RETURN_ORDER_REQUESTED` event, or cancelled without exactly 1 `RETURN_ORDER_CANCELLED` event                                                                                                                                              |
| `insider`           | `insider_payment_financial_events_completeness.sql`   | `PAYMENTS.FINANCIAL_EVENTS`            | daily         | membership payment tokens must have exactly one `INSIDER_MEMBERSHIP_PAYMENT` event with correct amount                                                                                                                                                           |
| `insider`           | `financial_events_insider_trialing_or_active.sql`     | `PAYMENTS.FINANCIAL_EVENTS`            | daily         | trialing/active membership events missing for recently created/renewed memberships                                                                                                                                                                               |
| `payment_plan`      | `payment_plan_enrollment_completeness_events.sql`     | `PRODUCTION.PAYMENT_PLANS`             | daily         | every enrollment must emit exactly one `RETAILER_PAYMENT_PLAN_ENROLLED` event                                                                                                                                                                                    |
| `payments`          | `payment_financial_events_accuracy.sql`               | `PAYMENTS.PAYMENTS`                    | daily         | `expected_financial_impact <> net_financial_event_amount` (COMPLETE payments net to `original_amount_minor`/`amount_minor`; others net to 0 across `PAYMENT_COMPLETED`/`PAYMENT_FAILED`/`PAYMENT_DISPUTED`)                                                      |
| `payments`          | `payment_financial_events_completeness.sql`           | `PAYMENTS.PAYMENTS`                    | daily         | completed, non-`INSTRUMENT_LINKING_CHARGE`, non-internal-transfer, amount > 1, non-internal-brand payment with **zero** financial events of any type                                                                                                             |
| `ops_enablement`    | `financial_events_creation_delay.sql`                 | `PAYMENTS.FINANCIAL_EVENTS`            | every_4_hours | `CREATED_AT` after `EMITTED_AT` by a non-trivial amount — pipeline delay, not a data-correctness mismatch; treat as an infra/latency signal rather than Phase 3's classification buckets                                                                         |
| `ads`               | `ads_payment_financial_events_completeness.sql`       | `PAYMENTS.PAYMENTS`                    | daily         | ads payment records must have exactly one `ADS_ADVERTISER_PAYMENT` event with correct amount                                                                                                                                                                     |
| `shipping`          | `shipped_brand_orders_missing_shipped_event.sql`      | `PRODUCTION.BRAND_ORDERS`              | daily         | shipped brand orders must have exactly 1 event covering both `RETAILER_BRAND_ORDER_SHIPPED` and `BRAND_BRAND_ORDER_SHIPPED`                                                                                                                                      |

## Common building blocks across these validators

- **Sign convention for financial events**: `ANALYTICS.CORE_VALUE.FINANCIAL_EVENT_STRUCTURED_CONFIG`
  maps `event_type` → `event_group` and an `inverse_sign` flag. Net amount for a group is
  `SUM(amount_minor * IFF(inverse_sign, -1, 1))`. Always join through this config rather than
  hardcoding which event types are positive/negative — the config is the source of truth and can
  change.
- **Idempotence-token linkage**: several completeness checks match events to their source record
  via `SPLIT_PART(idempotence_token, ':', 2) = <token>`. If a mismatch looks like a "missing
  event," first confirm the idempotence token format actually matches what the emitter writes —
  a token-format change is a common silent-breakage cause.
- **Invoice debt direction**: `FINANCIAL_INVOICES.DEBT_DIRECTION` (`PUSH`/`PULL`/etc.) plus
  `LIABLE_ENTITY_TOKEN` determine sign, not the invoice type alone.
- **Issue report gating**: invoice/event mismatch validators for brand orders explicitly skip
  orders with unassessed issue reports to avoid false positives during partial assessment — don't
  mistake a skipped/gated order for "passing."
