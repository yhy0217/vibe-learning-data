"""
Shipbob inventory history ingestion. Lands POST /2026-07/inventory/history:query into
a raw (full payload) layer, one row per inventory event, then rebuilds a typed layer
from it.

Upsert, never delete, on the raw layer: ShipBob serves only a rolling 90 days and
events never change once written, so each run merges whatever the window returned and
keeps everything older. An amend (delete the window, reinsert) would drop rows that
have since aged out of the API, or that a failed brand group did not re-fetch.

Rebuild for the typed layer: raw holds one row per event, so a rebuild from it is
always complete. RAW_SHIPBOB.SHIPBOB_INVENTORY_HISTORY_EVENTS is the table to query.

_TEMP.SHIPBOB_INVENTORY_HISTORY_EVENTS_DECODED is exploratory: the same events in plain
warehouse terms (a transfer splits into a departure and an arrival row). It has no
contract and is not a source of truth.

Schedule: hourly. A brand group that fails in one run is re-read by the next run, an
hour later. Per-group fetch failures do not page Slack; a downstream check alerts once
when the same brand group hits 5 consecutive failed scheduled runs.

Window: the last 7 days ending today UTC. The overlap re-reads late events and covers
missed runs; re-reads are no-ops under the upsert. Trigger with config to change it:
  - lookback_days: 1-90. 90 is a full backfill of everything ShipBob still holds.
  - start / end: an explicit inclusive YYYY-MM-DD window; overrides lookback_days.
  - user_ids: comma-separated brands, to re-run one brand after a partial failure.

Buildings per brand: GET /2026-07/inventory-level/locations (active and inactive items),
unioned with buildings the brand has events at in the raw table, so a building that stops being listed is still
read while it has recent events. The receiving hub is read for every brand that has a
building: the listing names the hub only while a receiving order is on its way, which
is before the hub has the order's receipt events.
"""

import os
from datetime import datetime, timezone
from pathlib import Path

from dags.value.ingest.shipbob.utils.inventory_history_events_tasks import (
    DEFAULT_LOOKBACK_DAYS,
    GROUP_MAP_INDEX_TEMPLATE,
    RAW_TABLE,
    RETENTION_DAYS,
    SHIPBOB_SCHEMA,
    assert_any_brand_group_loaded,
    assert_no_consecutive_group_failures,
    load_raw_inventory_history_events_group,
    resolve_brand_groups as resolve_brand_groups_callable,
)
from dags.value.utils.alerts import FULFILLMENT_ALERTS_SLACK_CHANNEL
from faireflow.notifiers.slack import SlackNotifier
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from faireflow.operators.snowflake.table.upsert import (
    SnowflakeUpsertTableFromPandasDataFrameOperator,
)
from faireflow.utils.dag import FaireDagConfig
from include.config.constants import HEAVYWEIGHT_QUEUE

from airflow.providers.standard.operators.empty import EmptyOperator
from airflow.providers.standard.operators.python import PythonOperator
from airflow.sdk import DAG, Param
from airflow.task.trigger_rule import TriggerRule

CONTRACT_DIR = Path(__file__).resolve().parent / "checks"

RUN_TS_TEMPLATE = "{{ macros.datetime.utcnow().isoformat() }}"


def _from_raw_sql(filename: str) -> str:
    path = os.path.join(os.path.dirname(__file__), "sql", filename)
    with open(path) as f:
        return f.read().replace("__SCHEMA__", SHIPBOB_SCHEMA)


with DAG(  # noqa: AIR002 - schedule is set in FaireDagConfig
    **FaireDagConfig(
        dag_id="shipbob_ingest_inventory_history_events",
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
        # Handover point: data_interval_end of the last Airflow 2 run.
        start_date=datetime(2026, 12, 10, 13, 0, tzinfo=timezone.utc),
        # Hourly, so readers see an event within about 80 minutes: up to an hour until
        # the next fetch, then a run of 7 to 20 minutes. A run makes about 15 calls or
        # fewer per brand, at least one second apart, against ShipBob's limit of 150 a
        # minute per brand token, so it can overlap the other Shipbob DAGs. The 13:00
        # UTC run stays the one the once-a-day readers are timed after.
        schedule="0 * * * *",
        # Each run re-reads a lookback window ending now, not its data interval, so
        # one run covers any gap; replaying missed intervals would repeat the same read.
        catchup=False,
        tags=["datascience", "value", "shipbob"],
    ),
    description=(
        "Shipbob inventory history events -> "
        "RAW_SHIPBOB.SHIPBOB_RAW_INVENTORY_HISTORY_EVENTS and "
        "RAW_SHIPBOB.SHIPBOB_INVENTORY_HISTORY_EVENTS (Snowflake)."
    ),
    max_active_runs=1,
    params={
        "lookback_days": Param(
            DEFAULT_LOOKBACK_DAYS,
            type="integer",
            minimum=1,
            maximum=RETENTION_DAYS,
            description=(
                f"Days ending today UTC to re-read. {RETENTION_DAYS} backfills "
                "everything ShipBob still holds. Ignored when start or end is set."
            ),
        ),
        "start": Param(
            None,
            type=["null", "string"],
            description="Optional inclusive start date, YYYY-MM-DD.",
        ),
        "end": Param(
            None,
            type=["null", "string"],
            description="Optional inclusive end date, YYYY-MM-DD. Defaults to today.",
        ),
        "user_ids": Param(
            None,
            type=["null", "string"],
            description="Optional comma-separated Shipbob user IDs. Defaults to all.",
        ),
    },
) as dag:
    resolve_brand_groups = PythonOperator(
        task_id="resolve_brand_groups",
        python_callable=resolve_brand_groups_callable,
        op_kwargs={"run_ts": RUN_TS_TEMPLATE},
    )

    load_raw_inventory_history_events = (
        SnowflakeUpsertTableFromPandasDataFrameOperator.partial(
            task_id="load_raw_inventory_history_events",
            schema_name=SHIPBOB_SCHEMA,
            table_name=RAW_TABLE,
            create_sql="sql/create_raw_inventory_history_events.sql",
            # Both non-null by construction; see the note on load_raw_orders.
            id_cols=["user_id", "inventory_audit_event_id"],
            df_callable=load_raw_inventory_history_events_group,
            # Individual group failures self-heal on the next hourly run; Slack
            # alerting is gated on consecutive scheduled failures downstream.
            on_failure_callback=None,
            # In-process 500 retries already back off ~10.5 min per request; keep
            # Airflow retries at 1 so a stuck building does not stall the hourly run.
            retries=1,
            # Stamp layout version onto rendered_map_index so consecutive-failure
            # checks never mix runs across grouping or bucket-count changes.
            map_index_template=GROUP_MAP_INDEX_TEMPLATE,
        ).expand(
            df_callable_kwargs=resolve_brand_groups.output,
        )
    )

    # ONE_SUCCESS would start the contract and rebuild as soon as the first group
    # finished, while the rest were still upserting. Wait for every group instead; one
    # failed group still leaves raw complete for every other brand, so the typed layer
    # rebuilds as long as any group landed rows.
    any_brand_group_loaded = PythonOperator(
        task_id="any_brand_group_loaded",
        python_callable=assert_any_brand_group_loaded,
        op_kwargs={"load_task_id": "load_raw_inventory_history_events"},
        trigger_rule=TriggerRule.ALL_DONE,
        retries=0,
    )

    contract_raw_inventory_history_events = SnowflakeTableContractOperator(
        task_id="contract_raw_inventory_history_events",
        contract_file_location=str(
            CONTRACT_DIR / "raw_inventory_history_events_contract.yaml"
        ),
    )

    # Leaf that fails the run when any group failed, after the rebuild has still run.
    all_brand_groups_loaded = EmptyOperator(
        task_id="all_brand_groups_loaded",
        trigger_rule=TriggerRule.NONE_FAILED,
    )

    check_consecutive_group_failures = PythonOperator(
        task_id="check_consecutive_group_failures",
        python_callable=assert_no_consecutive_group_failures,
        op_kwargs={
            "load_task_id": "load_raw_inventory_history_events",
            "resolve_task_id": "resolve_brand_groups",
        },
        trigger_rule=TriggerRule.ALL_DONE,
        retries=0,
    )

    rebuild_inventory_history_events = SnowflakeRebuildTableOperator(
        task_id="rebuild_inventory_history_events",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_inventory_history_events",
        create_sql="sql/create_inventory_history_events.sql",
        sql=_from_raw_sql("rebuild_inventory_history_events_from_raw.sql"),
        primary_key=["inventory_audit_event_id"],
    )

    contract_inventory_history_events = SnowflakeTableContractOperator(
        task_id="contract_inventory_history_events",
        contract_file_location=str(
            CONTRACT_DIR / "inventory_history_events_contract.yaml"
        ),
    )

    rebuild_inventory_history_events_decoded = SnowflakeRebuildTableOperator(
        task_id="rebuild_inventory_history_events_decoded",
        schema_name="_temp",
        table_name="shipbob_inventory_history_events_decoded",
        sql=_from_raw_sql("rebuild_inventory_history_events_decoded.sql"),
        primary_key=["inventory_audit_event_id", "is_departure"],
    )

    (
        resolve_brand_groups
        >> load_raw_inventory_history_events
        >> any_brand_group_loaded
        >> contract_raw_inventory_history_events
    )
    load_raw_inventory_history_events >> all_brand_groups_loaded
    load_raw_inventory_history_events >> check_consecutive_group_failures
    (
        contract_raw_inventory_history_events
        >> rebuild_inventory_history_events
        >> contract_inventory_history_events
        >> rebuild_inventory_history_events_decoded
    )
