"""
Shipbob warehouse receiving order (WRO) ingestion. Lands GET /2026-07/receiving into a
raw (full payload) layer, then rebuilds three typed layers from it: one row per
receiving order, one per inventory item on an order, one per status event. The typed
layers only parse the payload into columns — no derived fields, filters or defaults —
so every row is recognisable in the source payload.

A second chain then lands GET /2026-07/receiving/{id}/boxes for the orders that are
open or changed in the lookback, into a raw layer and two typed layers: one row per
box (with ShipBob's arrival / counting / received timestamps) and one per element of
a box's item list (an item can appear more than once in a box). Pass `all_boxes: true` to fetch boxes for every order the brands have. The raw
boxes of a fetched order are replaced, not upserted, since ShipBob re-issues box ids
when it reworks an order; a fetch that would empty an order's boxes fails unless
`allow_box_removal: true` is passed.

This replaces the Analytics Platform `shipbob_wro_metadata` feed into
proj_fulfilled_by_faire.shipbob_wros as the source the core fulfillment models read.
That table is an upsert of a flattened (order, item, sku)
grain, so a SKU dropped or renamed on an order leaves its old row behind; a rebuild from
each order's latest payload has neither problem.

Full list, no window: GET /receiving filters on insert and completion dates but not on
last update, so there is no way to ask for "what changed". Every brand's full list is a
few hundred requests, so every run fetches everything and the typed layers are always a
complete picture. There is nothing to backfill.

Brand scope: every brand in brands.py, or the subset named by the `user_ids` conf /
param. Use that to re-run one brand after a partial failure. `lookback_days` widens
the boxes refresh after an outage.
"""

from datetime import datetime, timedelta, timezone

from dags.value.ingest.shipbob.utils.warehouse_receiving_order_boxes_tasks import (
    build_warehouse_receiving_order_box_ingest_tasks,
)
from dags.value.ingest.shipbob.utils.warehouse_receiving_orders_tasks import (
    build_warehouse_receiving_order_ingest_tasks,
)
from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.notifiers.slack import SlackNotifier
from include.config.constants import HEAVYWEIGHT_QUEUE

from airflow.sdk import DAG

default_args = {
    "department": "Finance",
    "pillar": "Value",
    "pod": "Fulfillment",
    "owner": "derek.dai",
    "depends_on_past": False,
    "retries": 2,
    "retry_delay": timedelta(minutes=5),
    "queue": HEAVYWEIGHT_QUEUE,
    "on_failure_callback": SlackNotifier(channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL]),
}

with DAG(
    dag_id="shipbob_ingest_warehouse_receiving_orders",
    description=(
        "Shipbob warehouse receiving orders and their boxes -> "
        "RAW_SHIPBOB.SHIPBOB_RAW_WAREHOUSE_RECEIVING_ORDERS / "
        "SHIPBOB_RAW_WAREHOUSE_RECEIVING_ORDER_BOXES and "
        "RAW_SHIPBOB.SHIPBOB_WAREHOUSE_RECEIVING_ORDERS / "
        "SHIPBOB_WAREHOUSE_RECEIVING_ORDER_ITEMS / "
        "SHIPBOB_WAREHOUSE_RECEIVING_ORDER_STATUS_HISTORY / "
        "SHIPBOB_WAREHOUSE_RECEIVING_ORDER_BOXES / "
        "SHIPBOB_WAREHOUSE_RECEIVING_ORDER_BOX_ITEMS (Snowflake)."
    ),
    start_date=datetime(2026, 12, 10, 8, 0, tzinfo=timezone.utc),
    # Daily, deliberately off 00:00 UTC. Before the rest of the Shipbob band (invoices
    # 11:00, inventory 11:30, snapshot 12:00, orders 12:30) so they don't share the
    # per-account rate-limit budget, and before the 09:00 core DAGs that read it. The
    # 11:30 inventory catalog then always postdates this snapshot, so every inventory
    # item on a fetched order has resolved by the time the 13:30 core DAGs run.
    schedule="0 8 * * *",
    catchup=False,
    max_active_runs=1,
    default_args=default_args,
    is_paused_upon_creation=True,
    params={
        "user_ids": None,
        "lookback_days": None,
        "all_boxes": False,
        "allow_box_removal": False,
    },
    tags=["datascience", "value", "shipbob"],
) as dag:
    orders = build_warehouse_receiving_order_ingest_tasks()
    build_warehouse_receiving_order_box_ingest_tasks(
        after=[orders["contract_orders"], orders["contract_status_history"]],
        all_groups_loaded=orders["all_groups_loaded"],
    )
