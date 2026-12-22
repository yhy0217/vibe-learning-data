"""Task callables and operator wiring for the boxes chain of
shipbob_ingest_warehouse_receiving_orders.

Boxes are only reachable by receiving order id (GET /receiving/{id}/boxes, no
filters), so each run costs one request per order chosen. The orders are chosen from
this run's SHIPBOB_WAREHOUSE_RECEIVING_ORDERS and its status history, rebuilt minutes
earlier by the orders chain: every order that is still open, plus any with a status
event or an edit inside the lookback.

The typed layers only parse the box payload into columns: no derived fields, filters
or defaults, so every row is recognisable in the source payload.

Raw rows are replaced per order, not upserted: GET /receiving/{id}/boxes returns an
order's complete current box set, and ShipBob re-issues box ids when an order is
reworked, so an upsert would keep the retired ids forever (the legacy
SHIPBOB_WRO_BOXES feed has exactly that defect). Each fetch group deletes the raw rows
of the orders it fetched and inserts what ShipBob returned, in one transaction. The
group fails instead if an order that holds boxes in raw came back with none, unless
the run passes `allow_box_removal: true`.

A full refresh (`all_boxes`) fetches boxes for every order; run it once after the
chain first lands, and after a long outage.
"""

import logging
import re
from contextlib import closing
from typing import Dict, List, Sequence, Set, Tuple

import pandas as pd
from dags.value.ingest.shipbob.utils.brands import BRANDS
from dags.value.ingest.shipbob.utils.credentials import (
    CRED_CONNECTIONS,
    fetch_brands_pat,
)
from dags.value.ingest.shipbob.utils.orders_flatteners import brand_groups
from dags.value.ingest.shipbob.utils.shipbob_client import SHIPBOB_HOST, ShipBobClient
from dags.value.ingest.shipbob.utils.warehouse_receiving_order_boxes_flatteners import (
    raw_warehouse_receiving_order_box_rows,
)
from dags.value.ingest.shipbob.utils.warehouse_receiving_orders_tasks import (
    CONTRACT_DIR,
    N_FETCH_GROUPS,
    RUN_TS_TEMPLATE,
    SHIPBOB_SCHEMA,
    _from_raw_sql,
)
from faireflow.operators.snowflake.check import SnowflakeSQLCheckOperator
from faireflow.operators.snowflake.table.amend import (
    SnowflakeAmendTableFromPandasDataFrameOperator,
)
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator

from airflow.exceptions import AirflowSkipException
from airflow.providers.standard.operators.python import PythonOperator
from airflow.sdk import BaseOperator
from airflow.task.trigger_rule import TriggerRule

logger = logging.getLogger(__name__)

ORDERS_TABLE = "shipbob_warehouse_receiving_orders"
STATUS_HISTORY_TABLE = "shipbob_warehouse_receiving_order_status_history"
RAW_BOXES_TABLE = "shipbob_raw_warehouse_receiving_order_boxes"
RAW_BOXES_COLUMNS = ["user_id", "wro_id", "box_id", "raw_payload", "_inserted_at"]

_NUMERIC_ID = re.compile(r"\d+")

# Days back over which a completed, cancelled or edited order is refreshed. One run a
# day plus a buffer for a failed run or two; the open orders are refreshed regardless.
DEFAULT_LOOKBACK_DAYS = 7
MAX_LOOKBACK_DAYS = 90

TERMINAL_STATUSES = ("Completed", "Cancelled")


def _setting(conf: dict, params: dict, key: str):
    value = conf.get(key)
    return value if value is not None else params.get(key)


def _truthy(value) -> bool:
    if isinstance(value, str):
        return value.strip().lower() in {"1", "true", "yes"}
    return bool(value)


def _lookback_days(value) -> int:
    if value is None or value == "":
        return DEFAULT_LOOKBACK_DAYS
    try:
        days = int(value)
    except (TypeError, ValueError) as err:
        raise ValueError(f"lookback_days must be an integer, got {value!r}") from err
    if not 1 <= days <= MAX_LOOKBACK_DAYS:
        raise ValueError(
            f"lookback_days must be between 1 and {MAX_LOOKBACK_DAYS}, got {days}"
        )
    return days


def _requested_user_ids(conf: dict, params: dict) -> List[str]:
    known_ids = sorted({str(v) for v in BRANDS.values()})
    requested = _setting(conf, params, "user_ids")
    if not requested:
        return known_ids
    if isinstance(requested, str):
        requested = [s.strip() for s in requested.split(",") if s.strip()]
    requested = {str(r).strip() for r in requested}
    unknown = sorted(requested - set(known_ids))
    if unknown:
        raise ValueError(
            f"user_ids not present in BRANDS: {unknown}. Add them to "
            "dags/value/ingest/shipbob/utils/brands.py first."
        )
    return [u for u in known_ids if u in requested]


def box_selection_sql(
    *, user_ids: Sequence[str], all_boxes: bool, lookback_days: int
) -> str:
    """The (user_id, wro_id) pairs whose boxes this run fetches.

    "Changed in the lookback" is any status event in the window or a bumped
    last_updated_date; ShipBob does not bump the latter when an order completes, so
    the status history is what catches completions and cancellations.
    """
    in_list = ", ".join(f"'{u}'" for u in user_ids)
    sql = (
        f"select o.user_id, o.wro_id\n"
        f"from {SHIPBOB_SCHEMA}.{ORDERS_TABLE} o\n"
        f"where o.user_id in ({in_list})\n"
    )
    if all_boxes:
        return sql + "order by o.user_id, o.wro_id"
    terminal = ", ".join(f"'{s}'" for s in TERMINAL_STATUSES)
    since = f"dateadd(day, -{lookback_days}, current_timestamp())"
    return sql + (
        f"    and (\n"
        f"        o.status not in ({terminal})\n"
        f"        or o.last_updated_date >= {since}\n"
        f"        or exists (\n"
        f"            select 1\n"
        f"            from {SHIPBOB_SCHEMA}.{STATUS_HISTORY_TABLE} s\n"
        f"            where s.wro_id = o.wro_id\n"
        f"                and s.user_id = o.user_id\n"
        f"                and s.status_at >= {since}\n"
        f"        )\n"
        f"    )\n"
        f"order by o.user_id, o.wro_id"
    )


def box_fill_condition(orders: Sequence[Sequence[str]]) -> str:
    """The raw rows one fetch group replaces: exactly the (user_id, wro_id) pairs it
    fetched, nothing else. Rendered into the amend's `delete from ... where`, so the
    ids are checked to be numeric before they are inlined.
    """
    by_user: Dict[str, List[str]] = {}
    for user_id, wro_id in orders:
        user_id, wro_id = str(user_id), str(wro_id)
        if not (_NUMERIC_ID.fullmatch(user_id) and _NUMERIC_ID.fullmatch(wro_id)):
            raise ValueError(
                f"Refusing to build a delete condition from non-numeric ids "
                f"({user_id!r}, {wro_id!r})."
            )
        by_user.setdefault(user_id, []).append(wro_id)
    if not by_user:
        raise ValueError("A fetch group must name at least one order.")
    clauses = []
    for user_id, wro_ids in sorted(by_user.items()):
        in_list = ", ".join(f"'{w}'" for w in sorted(set(wro_ids), key=int))
        clauses.append(f"(user_id = '{user_id}' and wro_id in ({in_list}))")
    return " or ".join(clauses)


def _select_orders(sql: str, context) -> List[tuple]:
    from faireflow.hooks.snowflake import SnowflakeHookFaire

    hook = SnowflakeHookFaire(snowflake_conn_id="snowflake_default")
    hook.set_session_parameters_from_airflow_context(context)
    with closing(hook.get_conn()) as connection:
        with closing(connection.cursor()) as cursor:
            cursor.execute(sql)
            return cursor.fetchall()


def _orders_with_raw_boxes(user_ids: Sequence[str], context) -> Set[Tuple[str, str]]:
    """The (user_id, wro_id) pairs that currently hold rows in the raw boxes table.
    Empty before the first run, when the table does not exist yet.
    """
    from snowflake.connector.errors import ProgrammingError

    in_list = ", ".join(f"'{u}'" for u in user_ids)
    sql = (
        f"select user_id, wro_id\n"
        f"from {SHIPBOB_SCHEMA}.{RAW_BOXES_TABLE}\n"
        f"where user_id in ({in_list})\n"
        f"group by 1, 2"
    )
    try:
        rows = _select_orders(sql, context)
    except ProgrammingError as exc:
        if "does not exist" in str(exc):
            return set()
        raise
    return {(str(u), str(w)) for u, w in rows}


def resolve_box_order_groups(run_ts="", **context) -> List[dict]:
    """Choose the orders whose boxes this run fetches, prove every brand involved
    has a PAT, and split the (user_id, wro_id) pairs into fetch groups — the mapped
    kwargs for load_raw_warehouse_receiving_order_boxes (`expand_kwargs`): each
    group's `df_callable_kwargs` and the `fill_condition` naming the raw rows it
    replaces.

    Pairs, not brands, are what is balanced: one brand can hold most of the open
    orders, and a group is one serial walk of its list.

    Settings come from dag_run.conf, else DAG params:
      - user_ids: comma-separated subset of brands.
      - lookback_days: refresh orders completed / cancelled / edited this many days
        back (default 7, max 90).
      - all_boxes: true fetches boxes for every order the brand has ever had.
      - allow_box_removal: true lets a group drop every raw box of an order that
        ShipBob now returns no boxes for; by default that fails the group.
    """
    dag_run = context.get("dag_run")
    conf = (getattr(dag_run, "conf", None) or {}) if dag_run else {}
    params = context.get("params") or {}

    user_ids = _requested_user_ids(conf, params)
    all_boxes = _truthy(_setting(conf, params, "all_boxes"))
    lookback_days = _lookback_days(_setting(conf, params, "lookback_days"))
    allow_box_removal = _truthy(_setting(conf, params, "allow_box_removal"))

    brands_pats = fetch_brands_pat()
    missing = [u for u in user_ids if not brands_pats.get(u)]
    if missing:
        raise ValueError(
            f"{len(missing)} of {len(user_ids)} brand(s) have no Shipbob PAT in any of "
            f"{CRED_CONNECTIONS}: {missing}. Add the credential, or pass user_ids to "
            "restrict this run to brands that have one."
        )

    sql = box_selection_sql(
        user_ids=user_ids, all_boxes=all_boxes, lookback_days=lookback_days
    )
    pairs = [[str(u), str(w)] for u, w in _select_orders(sql, context)]
    if not pairs:
        raise ValueError(
            f"No receiving orders selected for a boxes refresh from "
            f"{SHIPBOB_SCHEMA}.{ORDERS_TABLE} (all_boxes={all_boxes}, "
            f"lookback_days={lookback_days}, {len(user_ids)} brand(s)). There are "
            "always open orders, so the header table is empty or not what this run "
            "rebuilt."
        )

    with_raw_boxes = _orders_with_raw_boxes(user_ids, context)
    groups = brand_groups(pairs, N_FETCH_GROUPS)
    logger.info(
        "Selected %s receiving order(s) across %s brand(s) for a boxes refresh "
        "(all_boxes=%s, lookback_days=%s, allow_box_removal=%s); %s fetch group(s); "
        "%s of the selected orders currently hold raw boxes",
        len(pairs),
        len({u for u, _ in pairs}),
        all_boxes,
        lookback_days,
        allow_box_removal,
        len(groups),
        sum((u, w) in with_raw_boxes for u, w in pairs),
    )
    return [
        {
            "df_callable_kwargs": {
                "orders": group,
                "run_ts": run_ts,
                "orders_with_raw_boxes": [
                    [u, w] for u, w in group if (u, w) in with_raw_boxes
                ],
                "allow_box_removal": allow_box_removal,
            },
            "fill_condition": box_fill_condition(group),
        }
        for group in groups
    ]


def load_raw_warehouse_receiving_order_box_group(
    orders: Sequence[Sequence[str]] = (),
    run_ts: str = "",
    orders_with_raw_boxes: Sequence[Sequence[str]] = (),
    allow_box_removal: bool = False,
) -> pd.DataFrame:
    """Fetch the boxes of one group of (user_id, wro_id) pairs as raw landing rows.

    A rejected or missing PAT fails the group. An order whose boxes endpoint
    returns 404 (ShipBobClient maps it to []) contributes nothing: it was selected
    from our own header table, so it exists, but ShipBob no longer serves its boxes.

    The amend that follows deletes every raw row of every order in the group, so an
    order in `orders_with_raw_boxes` that came back empty would lose its boxes. That
    is refused unless `allow_box_removal` is set: a WRO deleted at source is the only
    legitimate way to get here, and it is rare enough to confirm by hand. A confirmed
    removal lands even when the group has nothing left to insert: an empty frame is
    returned so the amend still runs its delete, where a skip would run nothing.
    """
    brands_pats = fetch_brands_pat()
    clients: Dict[str, ShipBobClient] = {}

    all_rows: List[dict] = []
    n_missing_total = 0
    empty: List[Tuple[str, str]] = []
    for user_id, wro_id in orders:
        user_id, wro_id = str(user_id), str(wro_id)
        if user_id not in clients:
            token = brands_pats.get(user_id)
            if token is None:
                raise ValueError(
                    f"User ID {user_id} not found in any of the Shipbob connections."
                )
            clients[user_id] = ShipBobClient(pat=token, base_url=SHIPBOB_HOST)
        boxes = clients[user_id].get_wro_boxes(wro_id)
        rows, n_missing = raw_warehouse_receiving_order_box_rows(
            boxes, user_id=user_id, wro_id=wro_id, inserted_at=run_ts
        )
        if not rows and not n_missing:
            empty.append((user_id, wro_id))
        all_rows.extend(rows)
        n_missing_total += n_missing

    if n_missing_total:
        raise RuntimeError(
            f"{n_missing_total} box(es) from GET /receiving/{{id}}/boxes arrived "
            "without a box_id — failing rather than silently dropping them. BOX_ID is "
            "part of the raw key. Investigate before rerunning."
        )
    would_remove = sorted(
        set(empty) & {(str(u), str(w)) for u, w in orders_with_raw_boxes}
    )
    if would_remove and not allow_box_removal:
        raise RuntimeError(
            f"ShipBob returned no boxes for {len(would_remove)} receiving order(s) "
            f"that hold boxes in {SHIPBOB_SCHEMA}.{RAW_BOXES_TABLE}: {would_remove}. "
            "Loading this group would delete those rows. Confirm the orders were "
            "deleted at source, then rerun with allow_box_removal: true."
        )
    if would_remove:
        logger.warning(
            "allow_box_removal is set: dropping the raw boxes of %s order(s) ShipBob "
            "returned none for: %s",
            len(would_remove),
            would_remove,
        )
    logger.info(
        "Fetched %s box row(s) for %s receiving order(s); %s had no boxes",
        len(all_rows),
        len(orders),
        len(empty),
    )
    if not all_rows:
        if would_remove:
            # An empty frame still runs the amend, so the confirmed removal lands as a
            # delete-only transaction instead of being skipped with the insert.
            return pd.DataFrame(
                {column: pd.Series(dtype="string") for column in RAW_BOXES_COLUMNS}
            )
        # A skip runs no amend, so nothing is deleted either.
        raise AirflowSkipException("No boxes found for this group of receiving orders.")
    return pd.DataFrame(all_rows)


def build_warehouse_receiving_order_box_ingest_tasks(
    *, after: Sequence[BaseOperator], all_groups_loaded: BaseOperator
) -> dict:
    """Wire the boxes chain into the active DAG.

    `after` is the orders chain's header and status history contracts: the selection
    reads both typed tables, so they must have been rebuilt and passed.
    `all_groups_loaded` is the DAG's run-state leaf; the boxes fetch joins its
    upstream so a failed boxes group turns the run red.
    """
    resolve_orders = PythonOperator(  # noqa: AIR001
        task_id="resolve_box_order_groups",
        python_callable=resolve_box_order_groups,
        op_kwargs={"run_ts": RUN_TS_TEMPLATE},
    )

    # Amend, not upsert: each group replaces the raw rows of the orders it fetched
    # (delete on `fill_condition` + insert, one transaction), so a box id ShipBob has
    # retired disappears with the next fetch of its order. The operator also checks
    # that every buffer row satisfies the fill condition, so a group can only insert
    # rows for orders it deleted.
    load_raw = SnowflakeAmendTableFromPandasDataFrameOperator.partial(
        task_id="load_raw_warehouse_receiving_order_boxes",
        schema_name=SHIPBOB_SCHEMA,
        table_name=RAW_BOXES_TABLE,
        create_sql="sql/create_raw_warehouse_receiving_order_boxes.sql",
        # All three non-null by construction (see the orders chain for why a
        # nullable key column must never be added here).
        primary_key=["user_id", "wro_id", "box_id"],
        df_callable=load_raw_warehouse_receiving_order_box_group,
    ).expand_kwargs(resolve_orders.output)

    contract_raw = SnowflakeTableContractOperator(
        task_id="contract_raw_warehouse_receiving_order_boxes",
        contract_file_location=(
            f"{CONTRACT_DIR}/raw_warehouse_receiving_order_boxes_contract.yaml"
        ),
        # NONE_FAILED_MIN_ONE_SUCCESS for the same reason as the orders chain: wait
        # for every fetch group so the typed layers never rebuild from a half-written
        # raw, and do not fire at all when every group failed.
        trigger_rule=TriggerRule.NONE_FAILED_MIN_ONE_SUCCESS,
    )

    rebuild_items = SnowflakeRebuildTableOperator(
        task_id="rebuild_warehouse_receiving_order_box_items",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_warehouse_receiving_order_box_items",
        create_sql="sql/create_warehouse_receiving_order_box_items.sql",
        sql=_from_raw_sql("rebuild_warehouse_receiving_order_box_items_from_raw.sql"),
        # ShipBob does not key `box_items`: the history has items split by lot (with
        # or without a lot number) and items repeated outright, so the array
        # position is the only grain the payload guarantees.
        primary_key=["user_id", "wro_id", "box_id", "box_item_index"],
    )

    contract_items = SnowflakeTableContractOperator(
        task_id="contract_warehouse_receiving_order_box_items",
        contract_file_location=(
            f"{CONTRACT_DIR}/warehouse_receiving_order_box_items_contract.yaml"
        ),
    )

    rebuild_boxes = SnowflakeRebuildTableOperator(
        task_id="rebuild_warehouse_receiving_order_boxes",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_warehouse_receiving_order_boxes",
        create_sql="sql/create_warehouse_receiving_order_boxes.sql",
        sql=_from_raw_sql("rebuild_warehouse_receiving_order_boxes_from_raw.sql"),
        # The raw grain: boxes are fetched per (user_id, wro_id) and kept as returned.
        primary_key=["user_id", "wro_id", "box_id"],
    )

    contract_boxes = SnowflakeTableContractOperator(
        task_id="contract_warehouse_receiving_order_boxes",
        contract_file_location=(
            f"{CONTRACT_DIR}/warehouse_receiving_order_boxes_contract.yaml"
        ),
    )

    check_boxes_have_orders = SnowflakeSQLCheckOperator(
        task_id="warehouse_receiving_order_boxes__orders_exist",
        sql=_from_raw_sql("checks/warehouse_receiving_order_boxes__orders_exist.sql"),
    )

    list(after) >> resolve_orders >> load_raw >> contract_raw
    load_raw >> all_groups_loaded
    # Both typed tables read only the raw table, so they rebuild in parallel.
    contract_raw >> rebuild_items >> contract_items
    contract_raw >> rebuild_boxes >> contract_boxes >> check_boxes_have_orders

    return {"contract_raw": contract_raw, "contract_boxes": contract_boxes}
