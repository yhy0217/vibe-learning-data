"""
Shipbob inventory + product catalog ingestion (FAI: dimensions, weight, flags). Lands
GET /2026-07/inventory and GET /2026-07/product into a raw (full payload) layer, then
rebuilds typed structured layers from it.

Temporary: this data is slated to come from the Faire backend instead, and supports
the Fulfillment Finance models until then — prefer small additions over structural
investment.

Rebuild, not upsert: the API exposes no row-level updated_at and no way to filter to
recently-changed items, so every run pulls the whole catalog anyway, and only a
rebuild drops SKUs Shipbob has deleted.

The two pulls run in parallel, within a 150 req/min per-account budget shared with the
other Shipbob DAGs; see docs/reference/shipbob-ingest-inventory-dag.md.
"""

from datetime import datetime, timezone
from pathlib import Path

import pandas as pd
from dags.value.ingest.shipbob.utils.credentials import fetch_brands_pat
from dags.value.ingest.shipbob.utils.inventory_flatteners import (
    raw_inventory_rows,
    raw_product_rows,
)
from dags.value.ingest.shipbob.utils.shipbob_client import SHIPBOB_HOST, ShipBobClient
from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.notifiers.slack import SlackNotifier
from faireflow.operators.snowflake.check import SnowflakeSQLCheckOperator
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import (
    SnowflakeRebuildTableFromPandasDataFrameOperator,
    SnowflakeRebuildTableOperator,
)
from faireflow.utils.dag import FaireDagConfig
from include.config.constants import HEAVYWEIGHT_QUEUE

from airflow.sdk import DAG, TaskGroup
from airflow.sdk.exceptions import AirflowSkipException
from airflow.utils.trigger_rule import TriggerRule

SHIPBOB_SCHEMA = "raw_shipbob"
DAG_DIR = Path(__file__).resolve().parent
CONTRACT_DIR = DAG_DIR / "checks"
RUN_TS_KWARGS = {"run_ts": "{{ ts }}"}


def _from_raw_sql(filename: str) -> str:
    """Read sql/<filename>, substituting __SCHEMA__ for the resolved schema name."""
    return (
        (DAG_DIR / "sql" / filename).read_text().replace("__SCHEMA__", SHIPBOB_SCHEMA)
    )


def _client() -> ShipBobClient:
    token = fetch_brands_pat().get("default")
    if not token:
        raise ValueError(
            "No Shipbob credentials: set connection extra['default'] to PAT."
        )
    return ShipBobClient(pat=token, base_url=SHIPBOB_HOST)


def _raw_df(rows, n_missing: int, *, id_name: str, endpoint: str) -> pd.DataFrame:
    if n_missing:
        raise RuntimeError(
            f"{n_missing} record(s) from {endpoint} arrived without a {id_name} — "
            "failing rather than silently dropping them. Investigate before rerunning."
        )
    if not rows:
        # Skip rather than rebuild: an empty response would otherwise wipe the table.
        raise AirflowSkipException(f"No records returned from {endpoint}.")
    return pd.DataFrame(rows)


def load_raw_inventory(run_ts=""):
    rows, n_missing = raw_inventory_rows(
        _client().get_all_inventories(), inserted_at=run_ts
    )
    return _raw_df(
        rows, n_missing, id_name="inventory_id", endpoint="GET /2026-07/inventory"
    )


def load_raw_products(run_ts=""):
    rows, n_missing = raw_product_rows(_client().get_products(), inserted_at=run_ts)
    return _raw_df(rows, n_missing, id_name="id", endpoint="GET /2026-07/product")


with DAG(  # noqa: AIR002 - schedule is set in FaireDagConfig
    **FaireDagConfig(
        dag_id="shipbob_ingest_inventory",
        default_task_owner="derek.dai",
        default_task_department="Finance",
        default_task_pillar="Value",
        default_task_pod="Fulfillment",
        default_task_retries=2,
        default_task_retry_delay=5 * 60,
        default_task_on_failure_callback=SlackNotifier(
            channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL]
        ),
        default_args={"queue": HEAVYWEIGHT_QUEUE},
        # The data_interval_end of the last Airflow 2 run. Full rebuild, so nothing to replay.
        start_date=datetime(2026, 12, 10, 11, 30, tzinfo=timezone.utc),
        # 30m after shipbob_ingest_invoices, which shares the account rate-limit
        # budget and runs 3-12m in prod.
        schedule="30 11 * * *",
        catchup=False,
        is_paused_upon_creation=True,
        tags=["datascience", "value", "shipbob"],
    ),
    description=(
        "Shipbob inventory + product catalog -> RAW_SHIPBOB.SHIPBOB_RAW_* and "
        "RAW_SHIPBOB.SHIPBOB_INVENTORY / SHIPBOB_PRODUCT_VARIANTS (Snowflake)."
    ),
    max_active_runs=1,
) as dag:
    with TaskGroup(group_id="inventory") as inventory_group:
        load_raw_inventory_task = SnowflakeRebuildTableFromPandasDataFrameOperator(
            task_id="load_raw",
            schema_name=SHIPBOB_SCHEMA,
            table_name="shipbob_raw_inventory",
            create_sql="sql/create_raw_inventory.sql",
            df_callable=load_raw_inventory,
            df_callable_kwargs=RUN_TS_KWARGS,
        )

        contract_raw_inventory = SnowflakeTableContractOperator(
            task_id="contract_raw",
            contract_file_location=CONTRACT_DIR / "raw_inventory_contract.yaml",
        )

        rebuild_inventory = SnowflakeRebuildTableOperator(
            task_id="rebuild_inventory",
            schema_name=SHIPBOB_SCHEMA,
            table_name="shipbob_inventory",
            create_sql="sql/create_inventory.sql",
            sql=_from_raw_sql("rebuild_inventory_from_raw.sql"),
            primary_key=["inventory_id"],
        )

        contract_inventory = SnowflakeTableContractOperator(
            task_id="contract",
            contract_file_location=CONTRACT_DIR / "inventory_contract.yaml",
        )

        (
            load_raw_inventory_task
            >> contract_raw_inventory
            >> rebuild_inventory
            >> contract_inventory
        )

    with TaskGroup(group_id="products") as products_group:
        load_raw_products_task = SnowflakeRebuildTableFromPandasDataFrameOperator(
            task_id="load_raw",
            schema_name=SHIPBOB_SCHEMA,
            table_name="shipbob_raw_products",
            create_sql="sql/create_raw_products.sql",
            df_callable=load_raw_products,
            df_callable_kwargs=RUN_TS_KWARGS,
        )

        contract_raw_products = SnowflakeTableContractOperator(
            task_id="contract_raw",
            contract_file_location=CONTRACT_DIR / "raw_products_contract.yaml",
        )

        rebuild_product_variants = SnowflakeRebuildTableOperator(
            task_id="rebuild_variants",
            schema_name=SHIPBOB_SCHEMA,
            table_name="shipbob_product_variants",
            create_sql="sql/create_product_variants.sql",
            sql=_from_raw_sql("rebuild_product_variants_from_raw.sql"),
            primary_key=["variant_id"],
        )

        contract_product_variants = SnowflakeTableContractOperator(
            task_id="contract",
            contract_file_location=CONTRACT_DIR / "product_variants_contract.yaml",
        )

        (
            load_raw_products_task
            >> contract_raw_products
            >> rebuild_product_variants
            >> contract_product_variants
        )

    check_products_cover_inventory = SnowflakeSQLCheckOperator(
        task_id="products__cover_inventory",
        sql=_from_raw_sql("checks/products__cover_inventory.sql"),
        # A skipped TaskGroup must not take this check down with it, or the run goes
        # green with the two tables holding different catalog generations.
        trigger_rule=TriggerRule.ALL_DONE,
    )

    [inventory_group, products_group] >> check_products_cover_inventory
