"""
Rebuilds CORE_VALUE.FULFILLMENT_SHIPMENT_ITEMS from shipping.fulfillment_shipment_items,
the items on each outbound shipment. Product and ShipBob inventory item come from the
request item's vendor match; brand and center keys come from
core_value.fulfillment_shipments, so this is the one core fact built on another fact. On a
batched shipment the brand order is the member that holds the item's product option, or
else the member a canceled order item of that option was moved off.

Rebuild for the same reason as fulfillment_shipments: no single recency filter finds
every row needing a rewrite.
"""

from datetime import datetime, timezone
from pathlib import Path

from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.notifiers.slack import SlackNotifier
from faireflow.operators.sensor import FaireTaskSensor
from faireflow.operators.snowflake.check import SnowflakeSQLCheckOperator
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from faireflow.utils.dag import faire_dag
from include.snowflake_datasets import SnowflakeDatasetRef

from airflow.sdk import (  # noqa: F401  # dag_discovery_safe_mode requires "airflow" in this file
    DAG,
)

SCHEMA = "core_value"
TABLE = "fulfillment_shipment_items"

FULFILLMENT_SHIPMENT_ITEMS = SnowflakeDatasetRef(SCHEMA, TABLE)

# Reschedule so a waiting sensor releases its worker slot. Timeout is two thirds of the
# daily interval, capped at the 12h ceiling.
SENSOR_KWARGS = {
    "mode": "reschedule",
    "retries": 5,
    "poke_interval": 20 * 60,
    "timeout": 12 * 60 * 60,
}


@faire_dag(
    dag_id="value_core_fulfillment_shipment_items",
    description=(
        "Outbound shipment item fact for Fulfilled by Faire, one row per item on a "
        "shipment leaving a fulfillment center."
    ),
    default_task_owner="derek.dai",
    default_task_department="Finance",
    default_task_pillar="Value",
    default_task_pod="Fulfillment",
    default_task_retries=2,
    default_task_retry_delay=5 * 60,
    default_task_on_failure_callback=SlackNotifier(
        channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL]
    ),
    # The data_interval_end of the last Airflow 2 run. Full rebuild, so nothing to replay.
    start_date=datetime(2026, 12, 1, 14, 0, tzinfo=timezone.utc),
    # After value_core_fulfillment_shipments at 13:30, the latest upstream.
    schedule="0 14 * * *",
    catchup=False,
    max_active_runs=1,
    tags=["datascience", "value", "core", "fulfillment"],
)
def value_core_fulfillment_shipment_items():
    rebuild = SnowflakeRebuildTableOperator(
        task_id="rebuild_fulfillment_shipment_items",
        schema_name=SCHEMA,
        table_name=TABLE,
        sql="sql/fulfillment_shipment_items.sql",
        primary_key=["fulfillment_shipment_item_key"],
        outlets=FULFILLMENT_SHIPMENT_ITEMS.producer_outlets,
    )

    # production.* has no partition to gate on, so only core_value inputs are sensed,
    # each on its contract. Brands and centers arrive through fulfillment_shipments.
    wait_for_shipments = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_shipments_contract",
        external_dag_id="value_core_fulfillment_shipments",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    wait_for_inventory_items = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_inventory_items_contract",
        external_dag_id="value_core_fulfillment_inventory_items",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    contract = SnowflakeTableContractOperator(
        task_id="contract",
        contract_file_location=(
            Path(__file__).resolve().parent
            / "checks"
            / "fulfillment_shipment_items_contract.yaml"
        ),
    )

    shipment_key_exists = SnowflakeSQLCheckOperator(
        task_id="fulfillment_shipment_items__shipment_key_exists",
        sql="sql/checks/fulfillment_shipment_items__shipment_key_exists.sql",
    )

    (
        [wait_for_shipments, wait_for_inventory_items]
        >> rebuild
        >> contract
        >> shipment_key_exists
    )


value_core_fulfillment_shipment_items()
