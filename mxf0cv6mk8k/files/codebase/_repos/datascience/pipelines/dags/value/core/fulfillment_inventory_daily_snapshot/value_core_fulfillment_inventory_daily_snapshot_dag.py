"""
Builds CORE_VALUE.FULFILLMENT_INVENTORY_DAILY_SNAPSHOT, one row per ShipBob as-of day per
slot location with what the slot held, and CORE_VALUE.FULFILLMENT_INVENTORY_DAILY_SNAPSHOT_ITEMS,
one row per slot-day per item in it. Both come from the Power BI occupancy snapshot
(raw_shipbob.shipbob_inventory_daily_snapshot), the only feed with bin-level inventory
until the backend models it.

Both tables amend on `snapshot_date`, the source as-of day, over the same window, so a
slot-day and its items are always rewritten together. Each run rewrites every as-of day
the raw table holds for pings in the last `lookback_days` days. The as-of lags the ping
by a day when Power BI's refresh is late, so the default window is three days rather
than one, leaving slack for a late or failed run. Widening `lookback_days` is
the backfill lever: `{"lookback_days": 10000}` rewrites all retained history in one run,
which is also what to do after a change to how a row is derived or after
fulfillment_slot_locations re-derives its versions, since an amend never revisits rows
outside its window.

Only slots in fulfillment_slot_locations can appear, empty or not, because the source is
occupancy and nothing lists bins that have never held stock. A rack's empty rows start at
its first observation rather than the dimension's 1900 backdate, so a rack discovered
today only adds rows inside the window and history stays consistent without a backfill.
"""

from datetime import datetime, timezone
from pathlib import Path

from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.notifiers.slack import SlackNotifier
from faireflow.operators.sensor import FaireTaskSensor
from faireflow.operators.snowflake.table.amend import SnowflakeAmendTableOperator
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.utils.dag import FaireDagConfig
from include.snowflake_datasets import SnowflakeDatasetRef

from airflow.sdk import Param

SCHEMA = "core_value"
FACT_TABLE = "fulfillment_inventory_daily_snapshot"
ITEMS_TABLE = f"{FACT_TABLE}_items"

CHECK_DIR = Path(__file__).parent / "checks"

FULFILLMENT_INVENTORY_DAILY_SNAPSHOT = SnowflakeDatasetRef(SCHEMA, FACT_TABLE)
FULFILLMENT_INVENTORY_DAILY_SNAPSHOT_ITEMS = SnowflakeDatasetRef(SCHEMA, ITEMS_TABLE)

# One day covers the as-of lagging the ping; the other two are slack for missed runs.
# See the module docstring.
LOOKBACK_DAYS = 3

# Reschedule so a waiting sensor releases its worker slot. Timeout is two thirds of the
# daily interval, capped at the 12h ceiling.
SENSOR_KWARGS = {
    "mode": "reschedule",
    "retries": 5,
    "poke_interval": 20 * 60,
    "timeout": 12 * 60 * 60,
}

with FaireDagConfig(
    dag_id="value_core_fulfillment_inventory_daily_snapshot",
    description=(
        "Daily snapshot of what every ShipBob slot location holds, with the items in it."
    ),
    default_task_owner="derek.dai",
    default_task_department="Finance",
    default_task_pillar="Value",
    default_task_pod="Fulfillment",
    default_task_retries=2,
    default_task_retry_delay=5 * 60,
    default_task_on_failure_callback=SlackNotifier(
        channels=[FULFILLMENT_ALERTS_SLACK_CHANNEL]
    ),
    # Handover from Airflow 2: the data_interval_end of its last run.
    start_date=datetime(2026, 12, 1, 14, tzinfo=timezone.utc),
    # After value_core_fulfillment_slot_locations at 13:30.
    schedule="0 14 * * *",
    catchup=True,
    max_active_runs=1,
    # Typed because `dag_run_conf_overrides_params` is on: a trigger can replace this,
    # and it reaches the fill_condition and the SQL. The schema rejects a non-integer
    # before either renders; both coerce again, so neither alone is load-bearing.
    params={
        "lookback_days": Param(LOOKBACK_DAYS, type="integer", minimum=1, maximum=10000)
    },
    tags=["datascience", "value", "core", "fulfillment"],
).dag() as dag:
    # Slot locations already waits on the snapshot ingest's typed_fidelity and on
    # centers, so sensing its contract covers both.
    wait_for_slot_locations = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_slot_locations_contract",
        external_dag_id="value_core_fulfillment_slot_locations",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    # Inventory items already waits on brands, so sensing its contract covers both.
    wait_for_inventory_items = FaireTaskSensor(
        task_id="wait_for_value_core_fulfillment_inventory_items_contract",
        external_dag_id="value_core_fulfillment_inventory_items",
        external_task_id="contract",
        **SENSOR_KWARGS,
    )

    # Must stay identical to the window in both selects, or an amend leaves gaps or
    # duplicates at the window edge. The null record is rewritten on every run.
    def fill_condition(key_column: str) -> str:
        return (
            "snapshot_date >= dateadd("
            "'day', {{ -(params.lookback_days | int(3)) }}, '{{ ds }}'::date)"
            f" or {key_column} = '-1'"
        )

    amend_items = SnowflakeAmendTableOperator(
        task_id=f"amend_{ITEMS_TABLE}",
        schema_name=SCHEMA,
        table_name=ITEMS_TABLE,
        create_sql=f"sql/create_{ITEMS_TABLE}.sql",
        sql=f"sql/{ITEMS_TABLE}.sql",
        fill_condition=fill_condition(f"{ITEMS_TABLE}_key"),
        # The items key is one slot-day and repeats per item; the pair with the natural
        # item id is unique. Not the item key, which is '-1' for every unresolved item.
        primary_key=[f"{ITEMS_TABLE}_key", "shipbob_inventory_id"],
        # Only the null record has a null shipbob_inventory_id.
        allow_nulls_in_primary_key=True,
        outlets=FULFILLMENT_INVENTORY_DAILY_SNAPSHOT_ITEMS.producer_outlets,
    )

    amend_fact = SnowflakeAmendTableOperator(
        task_id=f"amend_{FACT_TABLE}",
        schema_name=SCHEMA,
        table_name=FACT_TABLE,
        create_sql=f"sql/create_{FACT_TABLE}.sql",
        sql=f"sql/{FACT_TABLE}.sql",
        fill_condition=fill_condition(f"{FACT_TABLE}_key"),
        # Checks uniqueness and not-null on the buffer table before promoting.
        primary_key=[f"{FACT_TABLE}_key"],
        outlets=FULFILLMENT_INVENTORY_DAILY_SNAPSHOT.producer_outlets,
    )

    # Both contracts cross-check the other table, so they run after both amends.
    items_contract = SnowflakeTableContractOperator(
        task_id=f"contract_{ITEMS_TABLE}",
        contract_file_location=CHECK_DIR / f"{ITEMS_TABLE}_contract.yaml",
    )

    fact_contract = SnowflakeTableContractOperator(
        task_id="contract",
        contract_file_location=CHECK_DIR / f"{FACT_TABLE}_contract.yaml",
    )

    (
        [wait_for_slot_locations, wait_for_inventory_items]
        >> amend_items
        >> amend_fact
        >> [items_contract, fact_contract]
    )
