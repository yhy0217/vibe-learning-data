"""
Rebuilds CORE_VALUE.FULFILLMENT_INVENTORY_ITEMS: one row per ShipBob
inventory_id, joining the ShipBob inventory and product-variant ingestion
tables. Reference dataset of every product held in Fulfillment (ShipBob)
warehouses.

brand_token isn't on either ShipBob table, and shipbob_inventory.user_id is a
ShipBob account id that collides with canonical.brands.id and resolves to the
wrong brand -- so fulfillment_brand_key comes from value_core_fulfillment_brands
instead, joined on that ShipBob account id (never a direct canonical join).
fulfillment_brand_key is itself a ShipBob account id, not a Faire brand token --
see that table's contract for how to get from one to the other.

Also joins the backend catalog's measurements (production.product_options case and
unit physical_measurements, via shipping.fulfillment_product_vendor_matches) as
brand_case_* / brand_unit_* columns. raw_shipbob remains the source for fai_*: it is
a superset of the ShipBob measurements the backend holds.
"""

from datetime import datetime, timezone
from pathlib import Path

from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.notifiers.slack import SlackNotifier
from faireflow.operators.sensor import FaireTaskSensor
from faireflow.operators.snowflake.check import SnowflakeSQLCheckOperator
from faireflow.operators.snowflake.sensor import SnowflakeSQLSensor
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from faireflow.utils.dag import FaireDagConfig
from include.snowflake_datasets import SnowflakeDatasetRef

from airflow.sdk import DAG

SCHEMA = "core_value"
TABLE = "fulfillment_inventory_items"

FULFILLMENT_INVENTORY_ITEMS = SnowflakeDatasetRef(SCHEMA, TABLE)

with DAG(  # noqa: AIR002 - schedule is set in FaireDagConfig
    **FaireDagConfig(
        dag_id="value_core_fulfillment_inventory_items",
        default_task_owner="derek.dai",
        default_task_department="Finance",
        default_task_pillar="Value",
        default_task_pod="Fulfillment",
        default_task_retries=2,
        default_task_retry_delay=5 * 60,
        default_task_on_failure_callback=SlackNotifier(
            channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL]
        ),
        start_date=datetime(2026, 12, 1, 13, 0, tzinfo=timezone.utc),
        # Sits after shipbob_ingest_inventory's 11:30 UTC run; the task dependency
        # below on that DAG's rebuild tasks is the real gate. The backend ShipBob
        # measurements sync runs ~13:16 UTC, so brand_case_* lags it by a day.
        schedule="0 13 * * *",
        catchup=False,
        tags=["datascience", "value", "core", "fulfillment"],
    ),
    description="Reference dataset of every product held in Fulfillment (ShipBob) warehouses.",
    max_active_runs=1,
) as dag:
    # production carries no `ds` to sense. A stalled Fivetran mirror would otherwise
    # silently null brand_case_* / brand_unit_* for every option changed since.
    wait_for_physical_measurements = SnowflakeSQLSensor(
        task_id="wait_for_physical_measurements",
        sql=(
            "select 1 from production.physical_measurements "
            "having max(updated_at) >= dateadd(day, -2, current_date)"
        ),
        warehouse="AIRFLOW_SENSORS",
        poke_interval=10 * 60,
        timeout=6 * 60 * 60,
        mode="reschedule",
    )

    # Gate on Fivetran's sync_end replication watermark (not business updated_at) so
    # quiet periods still pass while a stalled shipping mirror holds the rebuild.
    wait_for_vendor_matches = SnowflakeSQLSensor(
        task_id="wait_for_vendor_matches",
        sql="sql/sensors/vendor_matches_fresh.sql",
        allow_null=False,
        warehouse="AIRFLOW_SENSORS",
        poke_interval=10 * 60,
        timeout=6 * 60 * 60,
        mode="reschedule",
    )

    rebuild = SnowflakeRebuildTableOperator(
        task_id="rebuild_fulfillment_inventory_items",
        schema_name=SCHEMA,
        table_name=TABLE,
        sql="sql/fulfillment_inventory_items.sql",
        primary_key=["fulfillment_inventory_item_key"],
        outlets=FULFILLMENT_INVENTORY_ITEMS.producer_outlets,
    )

    # All three upstreams are in this same deployment, so task sensors are
    # enough -- no canonical sensor needed. fulfillment_brands is joined by
    # ShipBob account id, never a direct canonical join.
    #
    # Gate on .contract, not the raw rebuild tasks: hazmat classification and
    # packaging/shipping dimensions have real physical/cost consequences if
    # wrong, so this follows the same high-stakes convention as
    # ads_charges_monthly's dependency on ads_campaign_states_daily.table_contract
    # rather than the majority pattern of depending on the bare rebuild task.
    # products__cover_inventory adds the one thing per-table contracts can't:
    # that both tables came from the same catalog generation.
    upstream_sensor_kwargs = {
        "poke_interval": 20 * 60,
        "timeout": 12 * 60 * 60,
        "retries": 5,
        "mode": "reschedule",
    }
    upstream_sensors = [
        FaireTaskSensor(
            task_id=f"wait_for_{external_dag_id}_{external_task_id.replace('.', '_')}",
            external_dag_id=external_dag_id,
            external_task_id=external_task_id,
            **upstream_sensor_kwargs,
        )
        for external_dag_id, external_task_id in [
            ("shipbob_ingest_inventory", "inventory.contract"),
            ("shipbob_ingest_inventory", "products.contract"),
            ("shipbob_ingest_inventory", "products__cover_inventory"),
            ("value_core_fulfillment_brands", "contract"),
        ]
    ]

    contract = SnowflakeTableContractOperator(
        task_id="contract",
        contract_file_location=(
            Path(__file__).parent
            / "checks"
            / "fulfillment_inventory_items_contract.yaml"
        ),
    )

    # The table drops the source unit columns, so a silent unit switch would
    # corrupt every fai_* value with nothing else to catch it.
    source_units_unchanged = SnowflakeSQLCheckOperator(
        task_id="fulfillment_inventory_items__source_units_unchanged",
        sql="sql/checks/fulfillment_inventory_items__source_units_unchanged.sql",
    )

    # A new packaging_requirement_id maps to no boolean and reads as all-false.
    no_new_packaging_requirement_ids = SnowflakeSQLCheckOperator(
        task_id="fulfillment_inventory_items__no_new_packaging_requirement_ids",
        sql="sql/checks/fulfillment_inventory_items__no_new_packaging_requirement_ids.sql",
    )

    # A new packaging_material_type_id falls out of the case and lands null.
    no_new_packaging_material_type_ids = SnowflakeSQLCheckOperator(
        task_id="fulfillment_inventory_items__no_new_packaging_material_type_ids",
        sql="sql/checks/fulfillment_inventory_items__no_new_packaging_material_type_ids.sql",
    )

    # Guards published product_option_token against active ShipBob vendor matches,
    # rejects conflicting SKU po_* tokens, and floors SKU regex agreement at 99%.
    vendor_matches_agree = SnowflakeSQLCheckOperator(
        task_id="fulfillment_inventory_items__vendor_matches_agree",
        sql="sql/checks/fulfillment_inventory_items__vendor_matches_agree.sql",
    )

    # A new backend unit maps to no conversion factor and lands brand_* as null.
    backend_units_known = SnowflakeSQLCheckOperator(
        task_id="fulfillment_inventory_items__backend_units_known",
        sql="sql/checks/fulfillment_inventory_items__backend_units_known.sql",
    )

    backend_case_agrees_with_scan = SnowflakeSQLCheckOperator(
        task_id="fulfillment_inventory_items__backend_case_agrees_with_scan",
        sql="sql/checks/fulfillment_inventory_items__backend_case_agrees_with_scan.sql",
    )

    upstream_sensors >> wait_for_physical_measurements >> rebuild
    upstream_sensors >> wait_for_vendor_matches >> rebuild
    (
        rebuild
        >> contract
        >> [
            source_units_unchanged,
            no_new_packaging_requirement_ids,
            no_new_packaging_material_type_ids,
            vendor_matches_agree,
            backend_units_known,
            backend_case_agrees_with_scan,
        ]
    )
