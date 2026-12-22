"""
Rebuilds CORE_VALUE.FULFILLMENT_BRANDS: one row per ShipBob brand that has sent
inventory into ShipBob for Fulfilled by Faire, keyed on an md5 of ShipBob's id for that
brand.

ShipBob numbers brands in its own namespace, unrelated to Faire's, and this table is
the translation between the two. One row per ShipBob brand is what keeps downstream
joins -- like value_core_fulfillment_inventory_items's -- from fanning out. One Faire
brand per ShipBob brand, and one ShipBob brand per Faire brand.

Which Faire brand a ShipBob brand is comes from a Faire product option token (po_*) on
its SKUs, never from the ShipBob id itself -- that collides with `canonical.brands.id`
on every row and lands on an unrelated brand. The WRO `sku` is the primary source
(already a bare token); brands with no WRO row are recovered from their own ShipBob
inventory item SKUs instead, using a snapshot of `raw_shipbob.shipbob_inventory` that
can be up to a day stale -- acceptable since brand identity rarely changes day to day.
Brands whose SKUs carry no po_* token at all (prepack-only brands, whose SKUs are
`pack-<vendor match token>`) fall back to the product on the backend's vendor match.
"""

from datetime import datetime, timezone
from pathlib import Path

from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.operators.sensor import FaireTaskSensor
from faireflow.operators.snowflake.sensor import SnowflakeSQLSensor
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from faireflow.utils.dag import FaireDagConfig
from include.snowflake_datasets import SnowflakeDatasetRef

from airflow.sdk import DAG

SCHEMA = "core_value"
TABLE = "fulfillment_brands"

FULFILLMENT_BRANDS = SnowflakeDatasetRef(SCHEMA, TABLE)

# canonical `ds` trails current_date by one day, which is also what `{{ ds }}` resolves
# to on a daily run -- so this waits for this interval's snapshot instead of a stale one.
CANONICAL_FRESH_SQL = "select 1 from {table} where ds >= '{{{{ ds }}}}'::date"

SENSOR_KWARGS = {
    "poke_interval": 10 * 60,
    "timeout": 12 * 60 * 60,
    "mode": "reschedule",
}

DAG_DIR = Path(__file__).parent

with DAG(  # noqa: AIR002 - schedule is set in FaireDagConfig
    **FaireDagConfig(
        dag_id="value_core_fulfillment_brands",
        description=(
            "Brand dimension bridging ShipBob accounts to Faire brands for Fulfilled by Faire."
        ),
        default_task_owner="derek.dai",
        default_task_department="Finance",
        default_task_pillar="Value",
        default_task_pod="Fulfillment",
        task_failure_alert_channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL],
        default_task_retries=2,
        default_task_retry_delay=5 * 60,
        # data_interval_end of the last Airflow 2 run, so the first AF3 run takes the next interval.
        start_date=datetime(2026, 12, 1, 9, 0, tzinfo=timezone.utc),
        # Sits after the WRO ingest's 08:00 run; the items contract sensor below is the real gate.
        schedule="0 9 * * *",
        catchup=False,
        max_active_runs=1,
        tags=["datascience", "value", "core", "fulfillment"],
    )
) as dag:
    rebuild = SnowflakeRebuildTableOperator(
        task_id="rebuild_fulfillment_brands",
        schema_name=SCHEMA,
        table_name=TABLE,
        sql="sql/fulfillment_brands.sql",
        primary_key=["fulfillment_brand_key"],
        outlets=FULFILLMENT_BRANDS.producer_outlets,
    )

    # Same deployment, so a task sensor is enough.
    wait_for_wro_items = FaireTaskSensor(
        task_id=(
            "wait_for_shipbob_ingest_warehouse_receiving_orders"
            "_contract_warehouse_receiving_order_items"
        ),
        external_dag_id="shipbob_ingest_warehouse_receiving_orders",
        external_task_id="contract_warehouse_receiving_order_items",
        retries=5,
        **SENSOR_KWARGS,
    )

    # canonical lives on the CDM deployment. Sensed by SQL rather than
    # FaireDatasetSensor/`api:`, which need cross-deployment HTTP conns that don't exist
    # in local or worktree Airflow -- those would make this DAG untestable outside prod.
    canonical_sensors = [
        SnowflakeSQLSensor(
            task_id=f"wait_for_canonical_{table}",
            sql=CANONICAL_FRESH_SQL.format(table=f"canonical.{table}"),
            warehouse="AIRFLOW_SENSORS",
            **SENSOR_KWARGS,
        )
        for table in ("brands", "product_options", "products")
    ]

    contract = SnowflakeTableContractOperator(
        task_id="contract",
        contract_file_location=DAG_DIR / "checks" / "fulfillment_brands_contract.yaml",
    )

    [wait_for_wro_items, *canonical_sensors] >> rebuild >> contract
