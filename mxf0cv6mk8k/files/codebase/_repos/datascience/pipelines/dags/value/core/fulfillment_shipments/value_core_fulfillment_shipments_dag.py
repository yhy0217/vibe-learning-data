"""
Rebuilds CORE_VALUE.FULFILLMENT_SHIPMENTS from shipping.fulfillment_shipments, the
outbound shipments leaving a fulfillment center for the retailer. Enriched with the
fulfillment request behind each one, the retailer address that request ships to, and
raw_shipbob.shipbob_shipments, which carries the fulfilling account, center,
carrier service and package measurements.

Rebuild rather than amend or upsert: a shipment mutates after creation -- status moves
on and the carrier timestamps fill in days later -- and those timestamps arrive through
shipping.shipments rather than fulfillment_shipments, so no single recency filter
finds every row needing a rewrite.
"""

from datetime import datetime, timedelta, timezone
from pathlib import Path

from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.notifiers.slack import SlackNotifier
from faireflow.operators.sensor import FaireTaskSensor
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from faireflow.utils.dag import FaireDagConfig
from include.snowflake_datasets import SnowflakeDatasetRef

from airflow.sdk import (  # noqa: F401  # dag_discovery_safe_mode requires "airflow" in this file
    DAG,
)

SCHEMA = "core_value"
TABLE = "fulfillment_shipments"

FULFILLMENT_SHIPMENTS = SnowflakeDatasetRef(SCHEMA, TABLE)
DAG_DIR = Path(__file__).resolve().parent

# Reschedule so a waiting sensor releases its worker slot. Timeout is two thirds of the
# daily interval, capped at the 12h ceiling.
SENSOR_KWARGS = {
    "mode": "reschedule",
    "retries": 5,
    "poke_interval": 20 * 60,
    "timeout": 12 * 60 * 60,
}

with FaireDagConfig(
    dag_id="value_core_fulfillment_shipments",
    description=(
        "Outbound shipment fact for Fulfilled by Faire, one row per shipment leaving a "
        "fulfillment center for the retailer."
    ),
    default_task_owner="derek.dai",
    default_task_department="Finance",
    default_task_pillar="Value",
    default_task_pod="Fulfillment",
    default_task_retries=2,
    default_task_retry_delay=timedelta(minutes=5).total_seconds(),
    default_task_on_failure_callback=SlackNotifier(
        channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL, "@derek.dai"]
    ),
    start_date=datetime(2026, 12, 1, 13, 30, tzinfo=timezone.utc),
    # After shipbob_ingest_orders at 12:30, which is the latest upstream. FaireTaskSensor
    # resolves the last upstream run before this run's data_interval_end, so running any
    # earlier would sense yesterday's orders while today's are still landing.
    schedule="30 13 * * *",
    catchup=False,
    max_active_runs=1,
    tags=["datascience", "value", "core", "fulfillment"],
).dag() as dag:
    rebuild = SnowflakeRebuildTableOperator(
        task_id="rebuild_fulfillment_shipments",
        schema_name=SCHEMA,
        table_name=TABLE,
        sql="sql/fulfillment_shipments.sql",
        primary_key=["fulfillment_shipment_key"],
        outlets=FULFILLMENT_SHIPMENTS.producer_outlets,
    )

    # production.* is the continuously replicated monolith staging layer, with no ds
    # partition or sync column to gate on, so only the ShipBob ingestion and the two
    # dimensions are sensed. Each is sensed on its contract, not its rebuild, so one
    # that failed its own checks does not become this table's foreign keys.
    wait_for_shipbob_orders = FaireTaskSensor(
        task_id="wait_for_shipbob_ingest_orders_contract_shipments",
        external_dag_id="shipbob_ingest_orders",
        external_task_id="contract_shipments",
        **SENSOR_KWARGS,
    )

    wait_for_brands = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_brands_contract",
        external_dag_id="value_core_fulfillment_brands",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    wait_for_centers = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_centers_contract",
        external_dag_id="value_core_fulfillment_centers",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    contract = SnowflakeTableContractOperator(
        task_id="contract",
        contract_file_location=DAG_DIR
        / "checks"
        / "fulfillment_shipments_contract.yaml",
    )

    (
        [wait_for_shipbob_orders, wait_for_brands, wait_for_centers]
        >> rebuild
        >> contract
    )
