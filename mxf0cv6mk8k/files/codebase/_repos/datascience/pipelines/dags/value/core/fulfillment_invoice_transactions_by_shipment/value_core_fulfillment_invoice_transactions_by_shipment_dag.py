"""
Rebuilds CORE_VALUE.FULFILLMENT_INVOICE_TRANSACTIONS_BY_SHIPMENT: one row per billed
outbound fulfillment shipment with what ShipBob billed Faire to ship it, by fee, rolled
up on fulfillment_shipment_key from the Outbound Shipping Cost lines of
CORE_VALUE.FULFILLMENT_INVOICE_TRANSACTIONS. A shipment with no outbound line yet has no
row; CORE_VALUE.FULFILLMENT_SHIPMENTS_SUMMARY is the one-row-per-shipment view.

Its own table rather than columns on the shipments fact: the invoice fact already joins
the shipments fact for its shipment key, so the shipments DAG reading the invoice fact
would make each wait on the other. Which fee counts as outbound shipping is the invoice
fact's cost_category; this only sums it.

Rebuilt rather than amended: a refund or re-bill on any later invoice changes a
shipment's total, so no slice of the output is ever final, and the table is one row per
shipment.

Sensed on the invoice fact's contract only: the table reads nothing else, and the fact
already waits on the shipments fact that the warn check below reads. The fact's warn-only
checks for unmapped fees and new credit reasons are not gated on: they flag a line for
mapping without stalling the DAGs that read it.

Warns, without failing, when an outbound line of a recorded shipment is still keyed
'-1', since the rollup and the summary leave that line out.
"""

from datetime import datetime, timezone
from pathlib import Path

from dags.value.fulfillment.utils.dag_config import fulfillment_dag
from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.notifiers.slack import SlackNotifier
from faireflow.operators.sensor import FaireTaskSensor
from faireflow.operators.snowflake.check import SnowflakeSQLCheckOperator
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator

SCHEMA = "core_value"
TABLE = "fulfillment_invoice_transactions_by_shipment"

CHECK_DIR = Path(__file__).resolve().parent / "checks"

# Reschedule so a waiting sensor releases its worker slot.
SENSOR_KWARGS = {
    "mode": "reschedule",
    "retries": 5,
    "poke_interval": 20 * 60,
    "timeout": 12 * 60 * 60,
}


# Keep the word "airflow" in this file: the dag processor's safe mode skips files without it.
@fulfillment_dag(
    dag_id="value_core_fulfillment_invoice_transactions_by_shipment",
    description=(
        "ShipBob-billed outbound shipping cost of each Fulfilled by Faire shipment, by "
        "fee, rolled up from the invoice transactions fact."
    ),
    default_task_owner="vasilis",
    default_task_department="Finance",
    task_failure_alert_channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL, "vasilis@faire.com"],
    default_task_retries=2,
    default_task_retry_delay=5 * 60,
    start_date=datetime(2026, 12, 1, 14, 30, tzinfo=timezone.utc),
    # After value_core_fulfillment_invoice_transactions at 14:00. FaireTaskSensor resolves the last upstream run before this run's
    # data_interval_end, so running any earlier would sense yesterday's invoices.
    schedule="30 14 * * *",
    catchup=False,
    max_active_runs=1,
    tags=["datascience", "value", "core", "fulfillment", "shipbob"],
)
def value_core_fulfillment_invoice_transactions_by_shipment():
    wait_for_invoice_transactions = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_invoice_transactions_contract",
        external_dag_id="value_core_fulfillment_invoice_transactions",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    rebuild = SnowflakeRebuildTableOperator(
        task_id=f"rebuild_{TABLE}",
        schema_name=SCHEMA,
        table_name=TABLE,
        sql=f"sql/{TABLE}.sql",
        primary_key=["fulfillment_shipment_key"],
    )

    contract = SnowflakeTableContractOperator(
        task_id="contract",
        contract_file_location=CHECK_DIR / f"{TABLE}_contract.yaml",
    )

    # A skip does not run on_failure_callback, hence the skip callback.
    check_no_unkeyed_recorded_lines = SnowflakeSQLCheckOperator(
        task_id="invoice_transactions_by_shipment__no_unkeyed_recorded_lines",
        sql="sql/checks/invoice_transactions_by_shipment__no_unkeyed_recorded_lines.sql",
        optional=True,
        retries=0,
        on_skipped_callback=SlackNotifier(channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL]),
    )

    (
        wait_for_invoice_transactions
        >> rebuild
        >> contract
        >> check_no_unkeyed_recorded_lines
    )


value_core_fulfillment_invoice_transactions_by_shipment()
