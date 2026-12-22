"""
Rebuilds CORE_VALUE.FULFILLMENT_UNIDENTIFIED_INBOUND_SHIPMENTS from
proj_fulfilled_by_faire.shipbob_unidentified_receiving_orders, the inventory ShipBob
received without a receiving order to attach it to. Column names follow the backend's
inbound-shipment vocabulary, matching value_core_fulfillment_inbound_shipments.

Rebuild rather than amend or upsert: a URO can stay open for months before ops links it
to a receiving order, so no time slice holds every row needing a rewrite. The table is
small enough that an incremental strategy would save nothing.
"""

from datetime import datetime, timezone
from pathlib import Path

from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.operators.sensor import FaireTaskSensor
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from faireflow.utils.dag import FaireDagConfig
from include.snowflake_datasets import SnowflakeDatasetRef

from airflow.sdk import DAG

SCHEMA = "core_value"
TABLE = "fulfillment_unidentified_inbound_shipments"

FULFILLMENT_UNIDENTIFIED_INBOUND_SHIPMENTS = SnowflakeDatasetRef(SCHEMA, TABLE)

# Reschedule so a waiting sensor releases its worker slot. Timeout is two thirds of the
# daily interval, capped at the 12h ceiling.
SENSOR_KWARGS = {
    "mode": "reschedule",
    "retries": 5,
    "poke_interval": 20 * 60,
    "timeout": 12 * 60 * 60,
}

with DAG(  # noqa: AIR002
    **FaireDagConfig(
        dag_id="value_core_fulfillment_unidentified_inbound_shipments",
        description=(
            "Unidentified inbound shipment fact for Fulfilled by Faire, one row per batch "
            "of inventory received without a receiving order to attach it to."
        ),
        default_task_owner="derek.dai",
        default_task_department="Finance",
        default_task_pillar="Value",
        default_task_pod="Fulfillment",
        start_date=datetime(2026, 12, 1, 10, 0, tzinfo=timezone.utc),
        # Must land strictly after value_core_fulfillment_inbound_shipments at 09:30, which
        # is itself after the 09:00 dimensions.
        schedule="0 10 * * *",
        catchup=False,
        max_active_runs=1,
        default_task_retries=2,
        default_task_retry_delay=5 * 60,
        task_failure_alert_channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL],
        tags=["datascience", "value", "core", "fulfillment"],
    )
) as dag:
    rebuild = SnowflakeRebuildTableOperator(
        task_id="rebuild_fulfillment_unidentified_inbound_shipments",
        schema_name=SCHEMA,
        table_name=TABLE,
        sql="sql/fulfillment_unidentified_inbound_shipments.sql",
        primary_key=["fulfillment_unidentified_inbound_shipment_key"],
        outlets=FULFILLMENT_UNIDENTIFIED_INBOUND_SHIPMENTS.producer_outlets,
    )

    wait_for_source = FaireTaskSensor(
        task_id="wait_for_shipbob_forecasting_load_shipbob_unidentified_receiving_orders",
        external_dag_id="shipbob_forecasting",
        external_task_id="load_shipbob_unidentified_receiving_orders",
        **SENSOR_KWARGS,
    )

    # Dimensions are sensed on their contract, not their rebuild, so one that failed its
    # own checks does not become this table's foreign keys.
    wait_for_brands = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_brands_contract",
        external_dag_id="value_core_fulfillment_brands",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    wait_for_inbound_shipments = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_inbound_shipments_contract",
        external_dag_id="value_core_fulfillment_inbound_shipments",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    contract = SnowflakeTableContractOperator(
        task_id="contract",
        contract_file_location=Path(__file__).parent
        / "checks"
        / "fulfillment_unidentified_inbound_shipments_contract.yaml",
    )

    (
        [wait_for_source, wait_for_brands, wait_for_inbound_shipments]
        >> rebuild
        >> contract
    )
