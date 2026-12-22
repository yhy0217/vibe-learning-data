"""
Rebuilds CORE_VALUE.FULFILLMENT_SLOT_LOCATIONS: a Type 2 dimension of ShipBob
slot locations, one row per location version, keyed on ShipBob's shelf id.

Only locations that have ever held stock are included. The source lists where inventory
sits, so a location that has never held any never appears.

Sourced from the Power BI occupancy snapshot (raw_shipbob.shipbob_inventory_daily_snapshot),
the only feed carrying bin addresses until the backend models slot locations. Versions
are re-derived from every retained snapshot day, so pruning that table would truncate
this dimension's history.

Rebuild rather than amend or upsert: closing a version rewrites its valid_to outside any
time slice, and a rerun or late day must not leave a stale version open.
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
TABLE = "fulfillment_slot_locations"

FULFILLMENT_SLOT_LOCATIONS = SnowflakeDatasetRef(SCHEMA, TABLE)
CONTRACT = Path(__file__).parent / "checks" / f"{TABLE}_contract.yaml"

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
        dag_id="value_core_fulfillment_slot_locations",
        description="Type 2 dimension of ShipBob slot locations.",
        default_task_owner="derek.dai",
        default_task_department="Finance",
        default_task_pillar="Value",
        default_task_pod="Fulfillment",
        default_task_retries=2,
        default_task_retry_delay=5 * 60,
        task_failure_alert_channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL],
        start_date=datetime(2026, 12, 1, 13, 30, tzinfo=timezone.utc),
        # After shipbob_ingest_inventory_daily_snapshot at 09:00. The sensor resolves the
        # last upstream run before this run's data_interval_end, so firing earlier would
        # sense yesterday's snapshot.
        schedule="30 13 * * *",
        catchup=False,
        max_active_runs=1,
        tags=["datascience", "value", "core", "fulfillment"],
    )
) as dag:
    rebuild = SnowflakeRebuildTableOperator(
        task_id="rebuild_fulfillment_slot_locations",
        schema_name=SCHEMA,
        table_name=TABLE,
        sql="sql/fulfillment_slot_locations.sql",
        primary_key=["fulfillment_slot_location_key"],
        outlets=FULFILLMENT_SLOT_LOCATIONS.producer_outlets,
    )

    # typed_fidelity is the snapshot DAG's last check, so a day that failed any of its
    # checks is not versioned here.
    wait_for_snapshot = FaireTaskSensor(
        task_id="wait_for_shipbob_ingest_inventory_daily_snapshot_typed_fidelity",
        external_dag_id="shipbob_ingest_inventory_daily_snapshot",
        external_task_id="typed_fidelity",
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
        contract_file_location=CONTRACT,
    )

    [wait_for_snapshot, wait_for_centers] >> rebuild >> contract
