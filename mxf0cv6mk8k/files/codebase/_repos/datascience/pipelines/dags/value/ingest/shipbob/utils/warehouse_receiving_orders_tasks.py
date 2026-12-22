"""Task callables and operator wiring for Shipbob warehouse receiving order ingestion.

shipbob_ingest_warehouse_receiving_orders builds its orders chain from here. The boxes
chain (warehouse_receiving_order_boxes_tasks: one GET per receiving order, selected
from the header this chain rebuilds) hangs off the tasks this returns.

Brands are fetched in groups, as in orders_tasks: GET /receiving needs a per-brand PAT,
but one writer per brand means that many concurrent MERGEs blocked on one table lock.

There is no window. GET /receiving filters on insert and completion dates but not on
last update, so a run that fetched only "recent" orders could never see a cancellation
or status edit on an old one. The full list is a few hundred requests across every
brand, which is cheaper than being wrong about what changed.
"""

import logging
from pathlib import Path
from typing import List

import pandas as pd
from dags.value.ingest.shipbob.utils.brands import BRANDS
from dags.value.ingest.shipbob.utils.credentials import (
    CRED_CONNECTIONS,
    fetch_brands_pat,
)
from dags.value.ingest.shipbob.utils.orders_flatteners import brand_groups
from dags.value.ingest.shipbob.utils.shipbob_client import SHIPBOB_HOST, ShipBobClient
from dags.value.ingest.shipbob.utils.warehouse_receiving_orders_flatteners import (
    raw_warehouse_receiving_order_rows,
)
from faireflow.operators.snowflake.check import SnowflakeSQLCheckOperator
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from faireflow.operators.snowflake.table.upsert import (
    SnowflakeUpsertTableFromPandasDataFrameOperator,
)

from airflow.exceptions import AirflowSkipException
from airflow.providers.standard.operators.empty import EmptyOperator
from airflow.providers.standard.operators.python import PythonOperator
from airflow.task.trigger_rule import TriggerRule

logger = logging.getLogger(__name__)

SHIPBOB_SCHEMA = "raw_shipbob"
SHIPBOB_DIR = Path(__file__).resolve().parents[1]
CONTRACT_DIR = SHIPBOB_DIR / "checks"

# Brands per run are fetched in this many parallel groups. Each group is one writer,
# so this is also the number of concurrent MERGEs into the raw table.
N_FETCH_GROUPS = 8

RUN_TS_TEMPLATE = "{{ macros.datetime.utcnow().isoformat() }}"


def _from_raw_sql(filename: str) -> str:
    """Read sql/<filename>, substituting __SCHEMA__ for the resolved schema name."""
    return (
        (SHIPBOB_DIR / "sql" / filename)
        .read_text()
        .replace("__SCHEMA__", SHIPBOB_SCHEMA)
    )


def resolve_brand_groups(run_ts="", **context) -> List[dict]:
    """Pick the brands this run covers, prove they all have a PAT, and split them
    into fetch groups — the mapped kwargs for load_raw_warehouse_receiving_order_group.

    A missing credential is raised here, before the fan-out and listing every
    offender at once, because grouping means one brand's failure takes its groupmates
    with it. `user_ids` (dag_run.conf or DAG params) narrows the run to specific
    brands, to re-run one after a partial failure.
    """
    dag_run = context.get("dag_run")
    conf = (getattr(dag_run, "conf", None) or {}) if dag_run else {}
    params = context.get("params") or {}

    known_ids = sorted({str(v) for v in BRANDS.values()})
    requested = conf.get("user_ids") or params.get("user_ids")
    if requested:
        if isinstance(requested, str):
            requested = [s.strip() for s in requested.split(",") if s.strip()]
        requested = {str(r).strip() for r in requested}
        unknown = sorted(requested - set(known_ids))
        if unknown:
            raise ValueError(
                f"user_ids not present in BRANDS: {unknown}. Add them to "
                "dags/value/ingest/shipbob/utils/brands.py first."
            )
        user_ids = [u for u in known_ids if u in requested]
    else:
        user_ids = known_ids

    brands_pats = fetch_brands_pat()
    missing = [u for u in user_ids if not brands_pats.get(u)]
    if missing:
        raise ValueError(
            f"{len(missing)} of {len(user_ids)} brand(s) have no Shipbob PAT in any of "
            f"{CRED_CONNECTIONS}: {missing}. Add the credential, or pass user_ids to "
            "restrict this run to brands that have one."
        )

    groups = brand_groups(user_ids, N_FETCH_GROUPS)
    logger.info(
        "Resolved %s brand(s) into %s fetch group(s)", len(user_ids), len(groups)
    )
    return [{"user_ids": group, "run_ts": run_ts} for group in groups]


def load_raw_warehouse_receiving_order_group(
    user_ids: List[str] = (),
    run_ts: str = "",
) -> pd.DataFrame:
    """Fetch every receiving order for one group of brands as raw landing rows.

    A brand whose PAT is missing or rejected fails the group rather than being
    skipped: a silent skip would leave that brand's rows stale under a green run.
    A brand that simply has no receiving orders contributes nothing and is fine.
    """
    brands_pats = fetch_brands_pat()

    all_rows: List[dict] = []
    n_missing_total = 0
    for user_id in user_ids:
        token = brands_pats.get(user_id) or brands_pats.get(str(user_id))
        if token is None:
            raise ValueError(
                f"User ID {user_id} not found in any of the Shipbob connections."
            )
        client = ShipBobClient(pat=token, base_url=SHIPBOB_HOST)
        wros = client.get_wros()
        rows, n_missing = raw_warehouse_receiving_order_rows(
            wros, user_id=str(user_id), inserted_at=run_ts
        )
        all_rows.extend(rows)
        n_missing_total += n_missing

    if n_missing_total:
        raise RuntimeError(
            f"{n_missing_total} receiving order(s) from GET /receiving arrived without "
            "an id — failing rather than silently dropping them. WRO_ID is half the "
            "upsert key. Investigate before rerunning."
        )
    if not all_rows:
        raise AirflowSkipException("No receiving orders found in this brand group.")
    return pd.DataFrame(all_rows)


def build_warehouse_receiving_order_ingest_tasks() -> dict:
    """Wire the fetch -> raw -> typed -> check chain into the active DAG.

    Returns the tasks a sibling chain hooks onto: `contract_raw` (raw is complete for
    this run), `contract_orders` and `contract_status_history` (those typed tables
    are rebuilt and checked) and `all_groups_loaded` (the run-state leaf).
    """
    resolve_brands = PythonOperator(  # noqa: AIR001
        task_id="resolve_brand_groups",
        python_callable=resolve_brand_groups,
        # Wall clock, not `{{ ts }}`: _INSERTED_AT records when the row was written.
        op_kwargs={"run_ts": RUN_TS_TEMPLATE},
    )

    load_raw = SnowflakeUpsertTableFromPandasDataFrameOperator.partial(
        task_id="load_raw_warehouse_receiving_orders",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_raw_warehouse_receiving_orders",
        create_sql="sql/create_raw_warehouse_receiving_orders.sql",
        # Both non-null by construction: the loader fails on an id-less order and
        # user_id comes from the group. Never add a nullable column here — under the
        # operator's default match_nulls=False a null key never matches, so it inserts
        # a fresh copy on every run.
        id_cols=["user_id", "wro_id"],
        df_callable=load_raw_warehouse_receiving_order_group,
    ).expand(
        df_callable_kwargs=resolve_brands.output,
    )

    contract_raw = SnowflakeTableContractOperator(
        task_id="contract_raw_warehouse_receiving_orders",
        contract_file_location=(
            f"{CONTRACT_DIR}/raw_warehouse_receiving_orders_contract.yaml"
        ),
        # NONE_FAILED_MIN_ONE_SUCCESS: wait for every brand group, then rebuild only
        # if none failed. ONE_SUCCESS fires on the first finished group while the
        # others are still merging, so the typed layers would rebuild from a
        # half-written raw (shipbob_ingest_orders hit exactly that). ALL_DONE fires
        # even when every group failed, rebuilding from a table this run never wrote
        # and reporting green. A failed group blocks the rebuild, so the typed layers
        # keep yesterday's vintage.
        trigger_rule=TriggerRule.NONE_FAILED_MIN_ONE_SUCCESS,
    )

    rebuild_items = SnowflakeRebuildTableOperator(
        task_id="rebuild_warehouse_receiving_order_items",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_warehouse_receiving_order_items",
        create_sql="sql/create_warehouse_receiving_order_items.sql",
        sql=_from_raw_sql("rebuild_warehouse_receiving_order_items_from_raw.sql"),
        primary_key=["user_id", "wro_id", "inventory_id"],
    )

    contract_items = SnowflakeTableContractOperator(
        task_id="contract_warehouse_receiving_order_items",
        contract_file_location=(
            f"{CONTRACT_DIR}/warehouse_receiving_order_items_contract.yaml"
        ),
    )

    rebuild_status_history = SnowflakeRebuildTableOperator(
        task_id="rebuild_warehouse_receiving_order_status_history",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_warehouse_receiving_order_status_history",
        create_sql="sql/create_warehouse_receiving_order_status_history.sql",
        sql=_from_raw_sql(
            "rebuild_warehouse_receiving_order_status_history_from_raw.sql"
        ),
        primary_key=["user_id", "wro_id", "status", "status_at"],
    )

    contract_status_history = SnowflakeTableContractOperator(
        task_id="contract_warehouse_receiving_order_status_history",
        contract_file_location=(
            f"{CONTRACT_DIR}/warehouse_receiving_order_status_history_contract.yaml"
        ),
    )

    rebuild_orders = SnowflakeRebuildTableOperator(
        task_id="rebuild_warehouse_receiving_orders",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_warehouse_receiving_orders",
        create_sql="sql/create_warehouse_receiving_orders.sql",
        sql=_from_raw_sql("rebuild_warehouse_receiving_orders_from_raw.sql"),
        # Not wro_id alone: ShipBob issued its own test shipment (840130) to two
        # accounts, and the typed layer keeps what the API returns.
        primary_key=["user_id", "wro_id"],
    )

    contract_orders = SnowflakeTableContractOperator(
        task_id="contract_warehouse_receiving_orders",
        contract_file_location=(
            f"{CONTRACT_DIR}/warehouse_receiving_orders_contract.yaml"
        ),
    )

    check_orders_cover_raw = SnowflakeSQLCheckOperator(
        task_id="warehouse_receiving_orders__cover_raw",
        sql=_from_raw_sql("checks/warehouse_receiving_orders__cover_raw.sql"),
    )

    all_brand_groups_loaded = EmptyOperator(
        task_id="all_brand_groups_loaded",
        # A leaf, and leaves are what Airflow evaluates for the run's state: a failed
        # brand group must never leave the run green, whatever the rebuild chain's
        # trigger rules do. NONE_FAILED, not ALL_SUCCESS: a group whose brands have
        # no receiving orders skips.
        trigger_rule=TriggerRule.NONE_FAILED,
    )

    resolve_brands >> load_raw >> contract_raw
    load_raw >> all_brand_groups_loaded
    # The three typed tables each read only the raw table, so they rebuild in parallel.
    contract_raw >> rebuild_items >> contract_items
    contract_raw >> rebuild_status_history >> contract_status_history
    contract_raw >> rebuild_orders >> contract_orders >> check_orders_cover_raw

    return {
        "contract_raw": contract_raw,
        "contract_orders": contract_orders,
        "contract_status_history": contract_status_history,
        "all_groups_loaded": all_brand_groups_loaded,
    }
