"""
Rebuilds CORE_VALUE.FULFILLMENT_INBOUND_SHIPMENTS from the RAW_SHIPBOB warehouse
receiving order tables (orders, items and status history), where inbound shipments are
called warehouse receiving orders. Column names follow
shipping.fulfillment_inbound_shipments, which becomes the source once the backend
backfills it.

Rebuild rather than amend or upsert: a shipment mutates for weeks after submission and
can disappear upstream, so no time slice holds every row needing a rewrite. The table
is small enough that an incremental strategy would save nothing.
"""

from datetime import datetime, timedelta, timezone
from pathlib import Path

from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.notifiers.slack import SlackNotifier
from faireflow.operators.sensor import FaireTaskSensor
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from include.snowflake_datasets import SnowflakeDatasetRef

from airflow.sdk import DAG

SCHEMA = "core_value"
TABLE = "fulfillment_inbound_shipments"

FULFILLMENT_INBOUND_SHIPMENTS = SnowflakeDatasetRef(SCHEMA, TABLE)

SENSOR_KWARGS = {
    "mode": "reschedule",
    "retries": 5,
    "poke_interval": 20 * 60,
    "timeout": 12 * 60 * 60,
}

default_args = {
    "department": "Finance",
    "pillar": "Value",
    "pod": "Fulfillment",
    "owner": "derek.dai",
    "depends_on_past": False,
    "retries": 2,
    "retry_delay": timedelta(minutes=5),
    "on_failure_callback": SlackNotifier(channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL]),
}

with DAG(
    dag_id="value_core_fulfillment_inbound_shipments",
    description=(
        "Inbound shipment fact for Fulfilled by Faire, one row per shipment of inventory "
        "into a fulfillment center."
    ),
    # The data_interval_end of the last Airflow 2 run, so the first run here is the next one.
    start_date=datetime(2026, 12, 1, 9, 30, tzinfo=timezone.utc),
    # Must land strictly after the 09:00 dimensions: FaireTaskSensor resolves the last
    # upstream run before this run's data_interval_end, so firing at 09:00 would sense
    # yesterday's while today's is mid-rebuild.
    schedule="30 9 * * *",
    catchup=False,
    max_active_runs=1,
    is_paused_upon_creation=True,
    default_args=default_args,
    tags=["datascience", "value", "core", "fulfillment"],
) as dag:
    rebuild = SnowflakeRebuildTableOperator(
        task_id="rebuild_fulfillment_inbound_shipments",
        schema_name=SCHEMA,
        table_name=TABLE,
        sql="sql/fulfillment_inbound_shipments.sql",
        primary_key=["fulfillment_inbound_shipment_key"],
        outlets=FULFILLMENT_INBOUND_SHIPMENTS.producer_outlets,
    )

    # Sources and dimensions are sensed on their contract, not their rebuild, so one
    # that failed its own checks does not feed this table.
    upstream = [
        FaireTaskSensor(
            task_id=f"wait_for_{external_dag_id}_{external_task_id}",
            external_dag_id=external_dag_id,
            external_task_id=external_task_id,
            **SENSOR_KWARGS,
        )
        for external_dag_id, external_task_id in [
            (
                "shipbob_ingest_warehouse_receiving_orders",
                "contract_warehouse_receiving_orders",
            ),
            (
                "shipbob_ingest_warehouse_receiving_orders",
                "contract_warehouse_receiving_order_items",
            ),
            (
                "shipbob_ingest_warehouse_receiving_orders",
                "contract_warehouse_receiving_order_status_history",
            ),
            ("value_core_fulfillment_brands", "contract"),
            ("value_core_fulfillment_centers", "contract"),
        ]
    ]

    contract = SnowflakeTableContractOperator(
        task_id="contract",
        contract_file_location=(
            Path(__file__).resolve().parent
            / "checks"
            / "fulfillment_inbound_shipments_contract.yaml"
        ),
    )

    upstream >> rebuild >> contract
