"""
Rebuilds CORE_VALUE.FULFILLMENT_CENTERS: one row per ShipBob fulfillment center
location, keyed on an md5 of the ShipBob location id.

The grain is the location rather than the building because ShipBob issues one building
several ids depending on context -- receiving, outbound, cross-dock -- and an invoice
line names whichever id billed it. `fulfillment_center_token` is the building rollup.

Sourced from the backend system of record (shipping.fulfillment_centers) with
geography from production.addresses, plus a hand-maintained block in the SQL for four
locations that bill Faire but that the backend does not model. That block is the part
to update when ShipBob adds a location; everything the backend knows about arrives on
its own.

Rebuild rather than upsert: the table is a handful of rows, and rebuild is the only
strategy that drops a location the backend has removed.
"""

from datetime import datetime, timezone
from pathlib import Path

from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.operators.snowflake.sensor import SnowflakeSQLSensor
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from faireflow.utils.dag import FaireDagConfig
from include.snowflake_datasets import SnowflakeDatasetRef

from airflow.sdk import DAG

SCHEMA = "core_value"
TABLE = "fulfillment_centers"

FULFILLMENT_CENTERS = SnowflakeDatasetRef(SCHEMA, TABLE)

# Floor the source must clear before a rebuild is allowed to promote. Four centers as of
# 2026-09-22; set below that so one decommission does not wedge the DAG, and above zero
# so a partial replica cannot truncate the dimension.
MIN_SOURCE_CENTERS = 3

with DAG(  # noqa: AIR002
    **FaireDagConfig(
        dag_id="value_core_fulfillment_centers",
        description="Dimension of the fulfillment centers Faire ships from.",
        default_task_owner="derek.dai",
        default_task_department="Finance",
        default_task_pillar="Value",
        default_task_pod="Fulfillment",
        task_failure_alert_channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL],
        default_task_retries=2,
        default_task_retry_delay=5 * 60,
        # Handover point: data_interval_end of the last Airflow 2 run (Airflow 2
        # started this DAG at datetime(2026, 9, 18)). Earlier runs belong to Airflow 2.
        start_date=datetime(2026, 12, 1, 9, tzinfo=timezone.utc),
        schedule="0 9 * * *",
        catchup=False,
        max_active_runs=1,
        tags=["datascience", "value", "core", "fulfillment"],
    ),
) as dag:
    # production carries no `ds`, so there is no snapshot to sense. A rebuild drops every
    # key absent from the run it promotes, so an existence check is not enough: a
    # half-replicated source would silently truncate the dimension. Hold until the source
    # carries at least MIN_SOURCE_CENTERS rows. A center being decommissioned below that
    # floor is meant to block the DAG rather than quietly shrink the table.
    wait_for_source = SnowflakeSQLSensor(
        task_id="wait_for_fulfillment_centers",
        sql=(
            "select 1 from shipping.fulfillment_centers "
            f"having count(1) >= {MIN_SOURCE_CENTERS}"
        ),
        warehouse="AIRFLOW_SENSORS",
        poke_interval=10 * 60,
        timeout=12 * 60 * 60,
        mode="reschedule",
    )

    rebuild = SnowflakeRebuildTableOperator(
        task_id="rebuild_fulfillment_centers",
        schema_name=SCHEMA,
        table_name=TABLE,
        sql="sql/fulfillment_centers.sql",
        primary_key=["fulfillment_center_key"],
        outlets=FULFILLMENT_CENTERS.producer_outlets,
    )

    contract = SnowflakeTableContractOperator(
        task_id="contract",
        contract_file_location=Path(__file__).parent
        / "checks"
        / "fulfillment_centers_contract.yaml",
    )

    wait_for_source >> rebuild >> contract
