"""
Builds CORE_VALUE.FULFILLMENT_INVOICE_TRANSACTIONS: one row per ShipBob billing
transaction, cost-categorised and keyed to the fulfillment brand and center.

Amends on `invoice_date` rather than `charge_date`, because the upstream ingest's API
window is invoice-based -- that is what actually gets refreshed there, and slicing on
charge_date would miss rows it re-fetched. Seven days would cover that window; the
lookback is 14 so that a missed or failed run leaves no gap.

Widening `lookback_days` is therefore also the backfill lever -- the window is
open-ended forward, so `{"lookback_days": 600}` rebuilds everything and cannot leave a
gap. Anything that changes how a row is derived needs one of those, since an amend
never revisits rows outside its window.

One caveat worth knowing before reading cost out of this table: the Elwood 2 cost-plus
exclusion is written but commented out in the SQL, so reimbursed activity lines at that
site are still counted as real cost.
"""

from datetime import datetime, timedelta, timezone
from pathlib import Path

from dags.value.utils.alerts import (
    FULFILLMENT_ALERTS_SLACK_CHANNEL,
    MATT_GARRELICK_SLACK_MENTION,
)
from faireflow.notifiers.slack import SlackFailureNotifier, SlackNotifier
from faireflow.operators.sensor import FaireExternalTaskSensor
from faireflow.operators.snowflake.check import SnowflakeSQLCheckOperator
from faireflow.operators.snowflake.table.amend import SnowflakeAmendTableOperator
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator

from airflow.sdk import DAG, Param

SCHEMA = "core_value"
TABLE = "fulfillment_invoice_transactions"

CHECK_DIR = Path(__file__).resolve().parent / "checks"

# 7 covers the ingest's API window; the other 7 are slack for missed runs. See the
# module docstring.
LOOKBACK_DAYS = 14

default_args = {
    "depends_on_past": False,
    "department": "Finance",
    "pillar": "Value",
    "pod": "Fulfillment",
    "owner": "derek.dai",
    "retries": 2,
    "retry_delay": timedelta(minutes=5),
    "on_failure_callback": SlackNotifier(channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL]),
}

MAPPING_CHECK_SKIP_ALERT = SlackFailureNotifier(
    channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL],
    metadata={"cc": MATT_GARRELICK_SLACK_MENTION},
)

SENSOR_KWARGS = {
    "allowed_states": ["success"],
    # Fail fast instead of poking until timeout when an upstream contract hard-fails,
    # soft-fails into a skip, or never runs because the producer broke upstream of it.
    "failed_states": ["failed", "skipped", "upstream_failed"],
    "deferrable": True,
    "poke_interval": 300,
    "timeout": 4 * 60 * 60,
}

# shipbob_ingest_inventory skips its load on an empty API response rather than wiping
# the catalog -- its own cross-group check carries trigger_rule=ALL_DONE for that
# reason. A skip there means yesterday's table is intact, not that anything broke, so
# this one sensor clears on it where the rest fail fast.
INVENTORY_SENSOR_KWARGS = {
    **SENSOR_KWARGS,
    "allowed_states": ["success", "skipped"],
    "failed_states": ["failed", "upstream_failed"],
}

with DAG(
    dag_id="value_core_fulfillment_invoice_transactions",
    description=(
        "ShipBob billing transactions as a Core fact, cost-categorised and keyed to the "
        "fulfillment center."
    ),
    start_date=datetime(2026, 12, 1, 14, tzinfo=timezone.utc),
    # After the last producer, value_core_fulfillment_shipments at 13:30; the sensors
    # below are the real gates.
    schedule="0 14 * * *",
    catchup=True,
    max_active_runs=1,
    default_args=default_args,
    # Typed because `dag_run_conf_overrides_params` is on: a trigger can replace this,
    # and it reaches four SQL templates. The schema rejects a non-integer before any of
    # them render; the templates coerce again, so neither alone is load-bearing.
    params={
        "lookback_days": Param(LOOKBACK_DAYS, type="integer", minimum=1, maximum=10000)
    },
    tags=["datascience", "value", "core", "fulfillment", "shipbob"],
) as dag:

    wait_for_invoices = FaireExternalTaskSensor(
        task_id="wait_for_shipbob_ingest_invoices",
        external_dag_id="shipbob_ingest_invoices",
        external_task_id="contract_invoice_transactions",
        # Producer runs at 11:00, this DAG at 14:00, so the run to sense is the one
        # three hours earlier in logical time. Same arithmetic for the rest.
        execution_delta=timedelta(hours=3),
        **SENSOR_KWARGS,
    )

    wait_for_brands = FaireExternalTaskSensor(
        task_id="wait_for_value_core_fulfillment_brands",
        external_dag_id="value_core_fulfillment_brands",
        external_task_id="contract",
        execution_delta=timedelta(hours=5),
        **SENSOR_KWARGS,
    )

    wait_for_centers = FaireExternalTaskSensor(
        task_id="wait_for_value_core_fulfillment_centers",
        external_dag_id="value_core_fulfillment_centers",
        external_task_id="contract",
        execution_delta=timedelta(hours=5),
        **SENSOR_KWARGS,
    )

    wait_for_inbound_shipments = FaireExternalTaskSensor(
        task_id="wait_for_value_core_fulfillment_inbound_shipments",
        external_dag_id="value_core_fulfillment_inbound_shipments",
        external_task_id="contract",
        execution_delta=timedelta(hours=4, minutes=30),
        **SENSOR_KWARGS,
    )

    wait_for_unidentified_inbound_shipments = FaireExternalTaskSensor(
        task_id="wait_for_value_core_fulfillment_unidentified_inbound_shipments",
        external_dag_id="value_core_fulfillment_unidentified_inbound_shipments",
        external_task_id="contract",
        execution_delta=timedelta(hours=4),
        **SENSOR_KWARGS,
    )

    # Guards brand_by_inventory against a failed rebuild of the catalog it reads.
    # Producer runs at 11:30.
    wait_for_inventory = FaireExternalTaskSensor(
        task_id="wait_for_shipbob_ingest_inventory",
        external_dag_id="shipbob_ingest_inventory",
        external_task_id="inventory.contract",
        execution_delta=timedelta(hours=2, minutes=30),
        **INVENTORY_SENSOR_KWARGS,
    )

    wait_for_shipments = FaireExternalTaskSensor(
        task_id="wait_for_value_core_fulfillment_shipments",
        external_dag_id="value_core_fulfillment_shipments",
        external_task_id="contract",
        execution_delta=timedelta(minutes=30),
        **SENSOR_KWARGS,
    )

    amend = SnowflakeAmendTableOperator(
        task_id=f"amend_{TABLE}",
        schema_name=SCHEMA,
        table_name=TABLE,
        create_sql=f"sql/create_{TABLE}.sql",
        sql=f"sql/{TABLE}.sql",
        # Must stay identical to the `where` in the select, or the amend leaves gaps or
        # duplicates at the window edge.
        fill_condition=(
            "invoice_date >= dateadd("
            "'day', {{ -(params.lookback_days | int(14)) }}, '{{ ds }}'::date)"
        ),
        # Checks uniqueness and not-null on the buffer table before promoting.
        primary_key=["invoice_transaction_id"],
        # Adds a column the select gains to the live table; rows outside the window
        # keep it null until a wider lookback_days restates them.
        alter_target_table_schema=True,
    )

    contract = SnowflakeTableContractOperator(
        task_id="contract",
        contract_file_location=CHECK_DIR / f"{TABLE}_contract.yaml",
    )

    check_amount_reconciles = SnowflakeSQLCheckOperator(
        task_id="invoice_transactions__amount_reconciles_to_invoice",
        sql="sql/checks/invoice_transactions__amount_reconciles_to_invoice.sql",
    )

    check_reference_types = SnowflakeSQLCheckOperator(
        task_id="invoice_transactions__no_new_reference_types",
        sql="sql/checks/invoice_transactions__no_new_reference_types.sql",
    )

    check_wro_reference_split = SnowflakeSQLCheckOperator(
        task_id="invoice_transactions__wro_reference_split_holds",
        sql="sql/checks/invoice_transactions__wro_reference_split_holds.sql",
    )

    # Warns rather than fails: a new ShipBob fee name should prompt a mapping, not
    # stall the DAG. A skip does not run on_failure_callback, hence the skip callback.
    check_no_unmapped_fees = SnowflakeSQLCheckOperator(
        task_id="invoice_transactions__no_unmapped_fees",
        sql="sql/checks/invoice_transactions__no_unmapped_fees.sql",
        optional=True,
        retries=0,
        on_skipped_callback=MAPPING_CHECK_SKIP_ALERT,
    )

    # Same warn path: an unknown CreditReason stays Excluded - Credits, so it would
    # not trip UNMAPPED. Lives here, not on fulfillment_shipments, because this DAG
    # owns the mapping.
    check_no_new_credit_reasons = SnowflakeSQLCheckOperator(
        task_id="invoice_transactions__no_new_credit_reasons",
        sql="sql/checks/invoice_transactions__no_new_credit_reasons.sql",
        optional=True,
        retries=0,
        on_skipped_callback=MAPPING_CHECK_SKIP_ALERT,
    )

    (
        [
            wait_for_invoices,
            wait_for_brands,
            wait_for_centers,
            wait_for_inbound_shipments,
            wait_for_unidentified_inbound_shipments,
            wait_for_shipments,
            wait_for_inventory,
        ]
        >> amend
        >> contract
        >> [
            check_amount_reconciles,
            check_reference_types,
            check_wro_reference_split,
            check_no_unmapped_fees,
            check_no_new_credit_reasons,
        ]
    )
