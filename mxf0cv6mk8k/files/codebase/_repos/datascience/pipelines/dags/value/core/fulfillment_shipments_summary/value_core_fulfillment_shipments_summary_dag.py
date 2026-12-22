"""
Airflow DAG that rebuilds CORE_VALUE.FULFILLMENT_SHIPMENTS_SUMMARY: every column of
CORE_VALUE.FULFILLMENT_SHIPMENTS with every cost column of
CORE_VALUE.FULFILLMENT_INVOICE_TRANSACTIONS_BY_SHIPMENT and a few hand-picked columns of
CORE_VALUE.FULFILLMENT_CENTERS and CORE_VALUE.FULFILLMENT_BRANDS alongside, one row per
outbound shipment. The primary table for downstream tooling that needs any fact about an
outbound Fulfilled by Faire shipment, operational or billed.

A derived model rather than cost columns on the shipments fact: shipments carry the
operational record and the invoice fact carries what was billed, so neither fact depends
on the other. Joining them here keeps that separation without every consumer repeating
the join.

Rebuilt rather than amended: every input is rebuilt daily, so any of yesterday's rows
can change.

Sensed on every input's contract. Each is rebuilt by its own DAG, so one input's
contract passing does not by itself say another's did.
"""

from datetime import datetime, timezone
from pathlib import Path

from dags.value.fulfillment.utils.dag_config import fulfillment_dag
from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.operators.sensor import FaireTaskSensor
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from include.snowflake_datasets import SnowflakeDatasetRef

SCHEMA = "core_value"
TABLE = "fulfillment_shipments_summary"

CHECK_DIR = Path(__file__).resolve().parent / "checks"

FULFILLMENT_SHIPMENTS_SUMMARY = SnowflakeDatasetRef(SCHEMA, TABLE)

# Reschedule so a waiting sensor releases its worker slot.
SENSOR_KWARGS = {
    "mode": "reschedule",
    "retries": 5,
    "poke_interval": 20 * 60,
    "timeout": 12 * 60 * 60,
}


@fulfillment_dag(
    dag_id="value_core_fulfillment_shipments_summary",
    description=(
        "Outbound Fulfilled by Faire shipments with what ShipBob billed to ship each, "
        "one row per shipment; the shipments fact joined to its shipping cost rollup, "
        "fulfillment center and brand."
    ),
    default_task_owner="vasilis",
    default_task_department="Finance",
    task_failure_alert_channels=[
        FULFILLMENT_ALERTS_SLACK_CHANNEL,
        "vasilis@faire.com",
    ],
    default_task_retries=2,
    default_task_retry_delay=5 * 60,
    start_date=datetime(2026, 12, 1, 15, 0, tzinfo=timezone.utc),
    # After value_core_fulfillment_invoice_transactions_by_shipment at 14:30, the latest
    # of its inputs. FaireTaskSensor resolves the last upstream run before this run's
    # data_interval_end, so running any earlier would sense yesterday's costs.
    schedule="0 15 * * *",
    catchup=False,
    max_active_runs=1,
    tags=["datascience", "value", "core", "fulfillment", "shipbob"],
)
def value_core_fulfillment_shipments_summary():
    wait_for_shipments = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_shipments_contract",
        external_dag_id="value_core_fulfillment_shipments",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    wait_for_invoice_transactions_by_shipment = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_invoice_transactions_by_shipment_contract",
        external_dag_id="value_core_fulfillment_invoice_transactions_by_shipment",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    wait_for_centers = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_centers_contract",
        external_dag_id="value_core_fulfillment_centers",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    wait_for_brands = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_brands_contract",
        external_dag_id="value_core_fulfillment_brands",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    rebuild = SnowflakeRebuildTableOperator(
        task_id=f"rebuild_{TABLE}",
        schema_name=SCHEMA,
        table_name=TABLE,
        sql=f"sql/{TABLE}.sql",
        primary_key=["fulfillment_shipment_key"],
        outlets=FULFILLMENT_SHIPMENTS_SUMMARY.producer_outlets,
    )

    contract = SnowflakeTableContractOperator(
        task_id="contract",
        contract_file_location=CHECK_DIR / f"{TABLE}_contract.yaml",
    )

    (
        [
            wait_for_shipments,
            wait_for_invoice_transactions_by_shipment,
            wait_for_centers,
            wait_for_brands,
        ]
        >> rebuild
        >> contract
    )


dag = value_core_fulfillment_shipments_summary()
