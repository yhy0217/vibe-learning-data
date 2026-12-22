"""
Shipbob order ingestion. Lands GET /2025-07/order into a raw (full payload) layer,
then rebuilds three typed layers from it: one row per order, one per shipment, one
per product per shipment. The task chain itself lives in orders_tasks.py, so the same
chain can be run over any window by triggering this DAG with start/end.

Shipments and line items are separate tables because flattening the payload straight
to line items cannot represent a shipment that carries no products except as an
all-null product row. Keeping them apart is what lets the line-item grain stay
non-null, and therefore safely keyable.

Rebuild, not upsert, for the typed layers: raw holds one row per order carrying its
latest payload, so a rebuild from the full raw table is always complete and
self-correcting. Upserting them would strand rows whenever a shipment drops a SKU.

Order window: dag_run.conf start/end, else DAG params, else a rolling 3-day window
ending today UTC, filtered on LastUpdateStartDate so recently fulfilled orders are
captured regardless of when they were created.

Brand scope: every brand in brands.py, or the subset named by the `user_ids` conf /
param. Use that to re-run one brand after a partial failure.

Filter: LastUpdate by default, which is what a scheduled run wants. Set
`use_last_update: false` to filter on creation date instead — each order then falls in
exactly one immutable window, which is what makes a set of manual windows able to
cover a history completely. start/end are inclusive.
"""

from datetime import datetime, timezone

from dags.value.ingest.shipbob.utils.orders_tasks import build_order_ingest_tasks
from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.utils.dag import FaireDagConfig
from include.config.constants import HEAVYWEIGHT_QUEUE

from airflow.sdk import DAG

# Empty strings so resolve_window falls through to its rolling 3-day default.
WINDOW_KWARGS = {
    "start": "{{ (dag_run.conf or {}).get('start') or params.start or '' }}",
    "end": "{{ (dag_run.conf or {}).get('end') or params.end or '' }}",
}

with DAG(  # noqa: AIR002
    **FaireDagConfig(
        dag_id="shipbob_ingest_orders",
        description=(
            "Shipbob orders -> RAW_SHIPBOB.SHIPBOB_RAW_ORDERS and "
            "RAW_SHIPBOB.SHIPBOB_ORDERS / SHIPBOB_SHIPMENTS / "
            "SHIPBOB_SHIPMENT_LINE_ITEMS (Snowflake)."
        ),
        default_task_owner="derek.dai",
        default_task_department="Finance",
        default_task_pillar="Value",
        default_task_pod="Fulfillment",
        task_failure_alert_channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL],
        default_task_retries=2,
        default_task_retry_delay=5 * 60,
        default_args={"queue": HEAVYWEIGHT_QUEUE},
        start_date=datetime(2026, 12, 10, 12, 30, tzinfo=timezone.utc),
        # Last in the Shipbob band (invoices 11:00, inventory 11:30, inventory daily
        # snapshot 12:00) so they don't share the per-account rate-limit budget.
        schedule="30 12 * * *",
        # The window is wall-clock (rolling 3 days), not the data interval: one run
        # covers any gap up to 3 days, so replaying missed intervals adds nothing.
        catchup=False,
        max_active_runs=1,
        is_paused_upon_creation=True,
        params={"start": None, "end": None, "user_ids": None, "use_last_update": None},
        tags=["datascience", "value", "shipbob"],
    ),
) as dag:
    build_order_ingest_tasks(window_kwargs=WINDOW_KWARGS)
