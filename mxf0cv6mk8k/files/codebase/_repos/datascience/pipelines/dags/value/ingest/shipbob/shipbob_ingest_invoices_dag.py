"""
Shipbob invoice ingestion. Lands GET /invoices and POST /transactions:query into a
raw (full payload) layer, then upserts a typed structured layer from that raw layer —
each API window is fetched once per run, not once per layer. The task chain itself
lives in invoices_tasks.py, so a one-off backfill DAG can rebuild it over a different
window without duplicating the ingest — see
docs/how-to/backfill-a-shipbob-invoice-window.md.

Billing window: dag_run.conf start/end, else DAG params, else a 7-day window ending
yesterday UTC (invoices aren't reliably available via the API until ~6h after
generation; see docs/explanation/shipbob-lookback-window-and-rate-limits.md).
"""

from datetime import datetime, timedelta, timezone

from dags.value.ingest.shipbob.utils.invoices_tasks import (
    build_default_args,
    build_invoice_ingest_tasks,
)

from airflow.sdk import DAG

default_args = build_default_args(retry_delay=timedelta(minutes=5))

# Empty strings so _resolve_window falls through to its rolling 7-day default.
WINDOW_KWARGS = {
    "start": "{{ (dag_run.conf or {}).get('start') or params.start or '' }}",
    "end": "{{ (dag_run.conf or {}).get('end') or params.end or '' }}",
}

with DAG(
    dag_id="shipbob_ingest_invoices",
    description="Shipbob invoices + invoice transactions -> RAW_SHIPBOB.SHIPBOB_RAW_* and RAW_SHIPBOB.SHIPBOB_* (Snowflake).",
    # Handover point: data_interval_end of the last Airflow 2 run.
    start_date=datetime(2026, 12, 10, 11, 0, tzinfo=timezone.utc),
    # Staggered 4h after legacy shipbob_billing's 07:00 UTC run so the two pipelines
    # don't poll the rate-limited Billing API at the same time during coexistence.
    schedule="0 11 * * *",
    catchup=False,
    max_active_runs=1,
    default_args=default_args,
    is_paused_upon_creation=True,
    params={"start": None, "end": None},
    tags=["datascience", "value", "shipbob"],
) as dag:
    build_invoice_ingest_tasks(
        window_kwargs=WINDOW_KWARGS,
        as_of_sql="'{{ ds }}'::date",
    )
