"""
Airflow 3 DAG: rebuilds CORE_VALUE.FULFILLMENT_INBOUND_SHIPMENT_ITEMS from
RAW_SHIPBOB.SHIPBOB_WAREHOUSE_RECEIVING_ORDER_ITEMS: one row per inventory item on an
inbound shipment.
Child of value_core_fulfillment_inbound_shipments; its contract checks the two agree.

Rebuild rather than amend or upsert: item quantities mutate for weeks after submission
and items can disappear upstream, so no time slice holds every row needing a rewrite.
"""

from datetime import datetime, timedelta, timezone
from pathlib import Path

from dags.value.fulfillment.utils.dag_config import fulfillment_dag
from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.notifiers.slack import SlackNotifier
from faireflow.operators.sensor import FaireTaskSensor
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from include.snowflake_datasets import SnowflakeDatasetRef

SCHEMA = "core_value"
TABLE = "fulfillment_inbound_shipment_items"
CHECKS_DIR = Path(__file__).resolve().parent / "checks"

FULFILLMENT_INBOUND_SHIPMENT_ITEMS = SnowflakeDatasetRef(SCHEMA, TABLE)

# Reschedule so a waiting sensor releases its worker slot. Timeout is two thirds of the
# daily interval, capped at the 12h ceiling.
SENSOR_KWARGS = {
    "mode": "reschedule",
    "retries": 5,
    "poke_interval": 20 * 60,
    "timeout": 12 * 60 * 60,
}


@fulfillment_dag(
    dag_id="value_core_fulfillment_inbound_shipment_items",
    description=(
        "Inbound shipment item fact for Fulfilled by Faire, one row per inventory item "
        "on a shipment into a fulfillment center."
    ),
    default_task_owner="derek.dai",
    default_task_department="Finance",
    default_task_retries=2,
    default_task_retry_delay=timedelta(minutes=5).total_seconds(),
    default_task_on_failure_callback=SlackNotifier(
        channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL]
    ),
    # data_interval_end of the last Airflow 2 run; the two deployments share no run history.
    start_date=datetime(2026, 12, 1, 13, 30, tzinfo=timezone.utc),
    # After value_core_fulfillment_inventory_items at 13:00, the latest upstream.
    # FaireTaskSensor resolves the last upstream run before this run's data_interval_end,
    # so running any earlier would sense yesterday's.
    schedule="30 13 * * *",
    catchup=False,
    max_active_runs=1,
    tags=["datascience", "value", "core", "fulfillment"],
)
def value_core_fulfillment_inbound_shipment_items():
    rebuild = SnowflakeRebuildTableOperator(
        task_id="rebuild_fulfillment_inbound_shipment_items",
        schema_name=SCHEMA,
        table_name=TABLE,
        sql="sql/fulfillment_inbound_shipment_items.sql",
        primary_key=["fulfillment_inbound_shipment_item_key"],
        outlets=FULFILLMENT_INBOUND_SHIPMENT_ITEMS.producer_outlets,
    )

    wait_for_source = FaireTaskSensor(
        task_id="wait_for_shipbob_ingest_warehouse_receiving_order_items_contract",
        external_dag_id="shipbob_ingest_warehouse_receiving_orders",
        external_task_id="contract_warehouse_receiving_order_items",
        **SENSOR_KWARGS,
    )

    # Upstream core tables are sensed on their contract, not their rebuild, so one that
    # failed its own checks does not feed this table.
    wait_for_inbound_shipments = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_inbound_shipments_contract",
        external_dag_id="value_core_fulfillment_inbound_shipments",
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
        contract_file_location=str(
            CHECKS_DIR / "fulfillment_inbound_shipment_items_contract.yaml"
        ),
    )

    (
        [wait_for_source, wait_for_inbound_shipments, wait_for_inventory_items]
        >> rebuild
        >> contract
    )


value_core_fulfillment_inbound_shipment_items()
