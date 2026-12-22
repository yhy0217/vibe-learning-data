-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

{% set _fetch = ti.xcom_pull(task_ids='fetch_invoices') %}
{% set from_iso = _fetch.from_iso if _fetch is mapping else ds %}
{% set to_iso = _fetch.to_iso if _fetch is mapping else ds %}
-- invoice amount should equal the sum of its transaction amounts (excludes Payment
-- invoices; lags 2 days on invoice_date so the API has time to settle). Bounded to
-- the actual invoice window this run fetched (fetch_invoices' XCom, validated
-- YYYY-MM-DD by _resolve_window), clamped to at most 2 days before __AS_OF__, so
-- retries validate exactly what they ingested and the check never scans full
-- history. __AS_OF__ is the run's logical date for the daily DAG; the backfill DAG
-- substitutes current_date(), because its windows are all long past and clamping
-- them to their own logical date would exclude the whole window. The join also
-- filters t.invoice_date (in ON, not WHERE, so an invoice with zero matching txns
-- still surfaces as a mismatch) so Snowflake can prune the transactions side
-- instead of scanning it fully.
--
-- The `is mapping` guard (falling back to `ds`) is for template dry-runs that never
-- execute fetch_invoices (e.g. the CI smoke test), where xcom_pull returns an empty
-- list instead of a dict — real runs always have fetch_invoices upstream, so this
-- check always sees the real dict there.
select count(*) = 0
from (
    select
          i.invoice_id
        , i.amount as invoice_amount
        , round(coalesce(sum(t.amount), 0), 2) as transaction_total
    from __SCHEMA__.shipbob_invoices i
        left join __SCHEMA__.shipbob_invoice_transactions t
            on i.invoice_id = t.invoice_id
            and t.invoice_date between '{{ from_iso }}'::date and '{{ to_iso }}'::date
    where i.invoice_type != 'Payment'
        and i.invoice_date between '{{ from_iso }}'::date and '{{ to_iso }}'::date
        and i.invoice_date <= dateadd('day', -2, __AS_OF__)
    group by 1, 2
    having round(abs(i.amount - round(coalesce(sum(t.amount), 0), 2)), 2) > 0.01
) mismatches
