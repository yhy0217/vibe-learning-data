"""
Publishes the Core (CORE_VALUE) fulfillment brand rate card dimension from
seed_value.fulfillment_brand_rate_card_history — renamed columns plus a
surrogate key, no filtering or added business logic.

Waits on the ingest DAG's contract task rather than its rebuild task, so a
source that failed its own quality checks is not republished to the Core
layer.
"""

from datetime import datetime, timedelta, timezone
from pathlib import Path

from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.operators.sensor import FaireExternalTaskSensor
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from faireflow.utils.dag import faire_dag

# Airflow's safe-mode DAG discovery skips files that never mention "airflow".

CORE_SCHEMA = "core_value"
CORE_TABLE = "fulfillment_brand_rate_card_history"

UPSTREAM_DAG_ID = "fulfillment_ingest_brand_rate_card"
UPSTREAM_CONTRACT_TASK_ID = "contract"

CONTRACT_FILE = (
    Path(__file__).resolve().parent
    / "checks"
    / "fulfillment_brand_rate_card_history_contract.yaml"
)

this_dag = faire_dag.with_defaults(
    default_task_owner="derek.dai",
    default_task_department="Finance",
    default_task_pillar="Value",
    default_task_pod="Fulfillment",
    task_failure_alert_channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL],
    default_task_retries=2,
    default_task_retry_delay=timedelta(minutes=5).total_seconds(),
)

# The data_interval_end of the last Airflow 2 run. Both this DAG and the ingest
# DAG run @weekly, so logical dates still line up and the sensor's zero
# execution_delta points at the right producer run.
START_DATE = datetime(2026, 11, 29, tzinfo=timezone.utc)


@this_dag(
    dag_id="value_core_fulfillment_brand_rate_card_history",
    start_date=START_DATE,
    schedule="@weekly",
    catchup=False,
    max_active_runs=1,
    description=(
        "Publish the Core fulfillment brand rate card dimension from the ETL "
        "rate card history table."
    ),
    tags=["datascience", "value", "fulfillment", "core_value"],
)
def value_core_fulfillment_brand_rate_card_history():
    wait_for_etl_contract = FaireExternalTaskSensor(
        task_id="wait_for_etl_contract",
        external_dag_id=UPSTREAM_DAG_ID,
        external_task_id=UPSTREAM_CONTRACT_TASK_ID,
        # Both DAGs are @weekly off the same start date, so the producer run to
        # sense is the one on this run's own logical date.
        execution_delta=timedelta(hours=0),
        allowed_states=["success"],
        # Fail fast instead of poking until timeout when the upstream contract
        # hard-fails, or soft-fails into a skip.
        failed_states=["failed", "skipped"],
        deferrable=True,
        poke_interval=300,
        timeout=2 * 60 * 60,
    )

    build_core_history = SnowflakeRebuildTableOperator(
        task_id="build_fulfillment_brand_rate_card_history",
        schema_name=CORE_SCHEMA,
        table_name=CORE_TABLE,
        sql="sql/fulfillment_brand_rate_card_history.sql",
        # Checks uniqueness and not-null on the buffer table before promoting.
        primary_key=["fulfillment_brand_rate_card_key"],
    )

    contract = SnowflakeTableContractOperator(
        task_id="contract",
        contract_file_location=CONTRACT_FILE,
    )

    wait_for_etl_contract >> build_core_history >> contract


value_core_fulfillment_brand_rate_card_history()
