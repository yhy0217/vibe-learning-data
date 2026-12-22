"""Shared task callables and operator wiring for Shipbob order ingestion.

shipbob_ingest_orders (daily, rolling 3-day window) builds its task chain from here.
The seam exists so a one-off backfill DAG can reuse the identical chain over a
different window instead of duplicating the ingest.

Brands are fetched in groups rather than one task per brand. GET /order needs a
per-brand PAT, so some fan-out is unavoidable, but the write does not have to fan out
with it. One writer per brand means that many concurrent MERGEs into one table, which
spend most of their time blocked on each other's table lock rather than doing work.
Grouping trades per-brand retry granularity for a small number of writers.
"""

import logging
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import List

import pandas as pd
from dags.value.ingest.shipbob.utils.brands import BRANDS
from dags.value.ingest.shipbob.utils.credentials import (
    CRED_CONNECTIONS,
    fetch_brands_pat,
)
from dags.value.ingest.shipbob.utils.orders_client import (
    build_orders_client,
    resolve_faire_channels,
)
from dags.value.ingest.shipbob.utils.orders_flatteners import (
    brand_groups,
    raw_order_rows,
)
from dags.value.ingest.shipbob.utils.shipbob_client import SHIPBOB_HOST
from faireflow.operators.snowflake.check import SnowflakeSQLCheckOperator
from faireflow.operators.snowflake.table.contract import SnowflakeTableContractOperator
from faireflow.operators.snowflake.table.rebuild import SnowflakeRebuildTableOperator
from faireflow.operators.snowflake.table.upsert import (
    SnowflakeUpsertTableFromPandasDataFrameOperator,
)

from airflow.providers.standard.operators.empty import EmptyOperator
from airflow.providers.standard.operators.python import PythonOperator
from airflow.sdk.exceptions import AirflowSkipException
from airflow.task.trigger_rule import TriggerRule

logger = logging.getLogger(__name__)

SHIPBOB_SCHEMA = "raw_shipbob"
SHIPBOB_DIR = Path(__file__).resolve().parent.parent
CONTRACT_DIR = SHIPBOB_DIR / "checks"
LOOKBACK_DAYS = 3

# Brands per run are fetched in this many parallel groups. Each group is one writer,
# so this is also the number of concurrent MERGEs into SHIPBOB_RAW_ORDERS.
N_FETCH_GROUPS = 8

RUN_TS_TEMPLATE = "{{ macros.datetime.utcnow().isoformat() }}"


def _nonempty(val):
    s = str(val).strip() if val is not None else ""
    return s or None


def resolve_window(start_kw: str, end_kw: str) -> "tuple[str, str]":
    """Return (from_iso, to_iso), both validated YYYY-MM-DD dates.

    Unlike the invoice pipeline this runs inside `df_callable`, which faireflow
    invokes with no Airflow context merged in, so conf/params must already have been
    templated into the kwargs by the caller. Validating here still means the Shipbob
    API calls and every check SQL only ever see a well-formed date.
    """
    start = _nonempty(start_kw)
    end = _nonempty(end_kw)
    today_utc = datetime.now(timezone.utc).date()

    if start and end:
        from_iso, to_iso = start[:10], end[:10]
    elif start:
        from_iso, to_iso = start[:10], today_utc.isoformat()
    elif end:
        from_iso, to_iso = end[:10], end[:10]
    else:
        # Ends today, not yesterday: LastUpdate filtering means an order shipped this
        # morning is already in scope, and a same-day re-read is just an upsert.
        from_day = today_utc - timedelta(days=LOOKBACK_DAYS - 1)
        from_iso, to_iso = from_day.isoformat(), today_utc.isoformat()

    try:
        date.fromisoformat(from_iso)
        date.fromisoformat(to_iso)
    except ValueError as e:
        raise ValueError(
            f"Invalid start/end window ({from_iso!r}, {to_iso!r}): must be YYYY-MM-DD."
        ) from e
    if from_iso > to_iso:
        raise ValueError(
            f"Invalid start/end window: from_iso ({from_iso!r}) is after to_iso "
            f"({to_iso!r})."
        )
    return from_iso, to_iso


def _from_raw_sql(filename: str) -> str:
    """Read sql/<filename>, substituting __SCHEMA__ for the resolved schema name."""
    with open(SHIPBOB_DIR / "sql" / filename) as f:
        return f.read().replace("__SCHEMA__", SHIPBOB_SCHEMA)


def _resolve_use_last_update(conf: dict, params: dict) -> bool:
    """Whether to filter on LastUpdate (default) or creation date.

    LastUpdate answers "what changed recently", which is what a scheduled run wants.
    It cannot tile a history, though: an order moves between windows every time it is
    touched, so anything last updated outside every window you ran is unreachable —
    and for recent data that is always "today". Creation date puts each order in
    exactly one immutable window, so a set of windows covering the range is complete.
    """
    for src in (conf, params):
        v = src.get("use_last_update")
        if v is not None:
            if isinstance(v, str):
                return v.strip().lower() not in ("false", "0", "no")
            return bool(v)
    return True


def resolve_brand_groups(start="", end="", run_ts="", **context) -> List[dict]:
    """Pick the brands this run covers, prove they all have a PAT, and split them
    into fetch groups — the mapped kwargs for load_raw_orders.

    Validating PATs here rather than inside each group is what keeps a missing
    credential from costing a whole group. Grouping means one brand's failure takes
    its groupmates with it, so the one failure that is knowable before any API call
    is made must be raised before the fan-out, listing every offender at once.

    `user_ids` (dag_run.conf or DAG params) narrows the run to specific brands. Use it
    to re-run a single brand after a partial failure, which grouping otherwise costs.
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

    use_last_update = _resolve_use_last_update(conf, params)
    groups = brand_groups(user_ids, N_FETCH_GROUPS)
    logger.info(
        "Resolved %s brand(s) into %s fetch group(s); filtering on %s",
        len(user_ids),
        len(groups),
        "LastUpdate" if use_last_update else "creation date",
    )
    return [
        {
            "user_ids": group,
            "run_ts": run_ts,
            "start": start,
            "end": end,
            "use_last_update": use_last_update,
        }
        for group in groups
    ]


def load_raw_order_group(
    user_ids: List[str] = (),
    start: str = "",
    end: str = "",
    run_ts: str = "",
    use_last_update: bool = True,
) -> pd.DataFrame:
    """Fetch one group of brands' orders and return them as raw landing rows.

    Every brand in the group is fetched before returning, so the group's write is a
    single MERGE. A brand whose PAT is missing fails the group rather than being
    skipped: a silent skip would leave that brand's rows stale with a green run. A
    brand with a PAT but no Faire channel is skipped and logged — it has no Faire
    orders to be stale about.
    """
    from_iso, to_iso = resolve_window(start, end)
    # Shipbob's date filters are end-exclusive: a request ending 2026-09-30 returns
    # nothing dated that day. start/end stay inclusive for callers and log messages,
    # so only the value handed to the API is advanced.
    api_end = (date.fromisoformat(to_iso) + timedelta(days=1)).isoformat()
    brands_pats = fetch_brands_pat()

    all_rows: List[dict] = []
    n_missing_total = 0
    unchanneled: List[str] = []
    for user_id in user_ids:
        token = brands_pats.get(user_id) or brands_pats.get(str(user_id))
        if token is None:
            raise ValueError(
                f"User ID {user_id} not found in any of the Shipbob connections."
            )
        client = build_orders_client(pat=token, base_url=SHIPBOB_HOST)
        if not resolve_faire_channels(client):
            # Being on the brand list without a Faire channel is a normal state, not an
            # error: brands.py carries brands that were onboarded but never went live,
            # and a brand with no Faire channel has no Faire orders to fetch. Failing
            # here took the whole group down with it, since round-robin grouping puts
            # one in nearly every group.
            #
            # This is not the silent-stale case the PAT check guards against.
            # resolve_faire_channels raises on a transport or API failure, so an empty
            # list means the channel list was read successfully and holds no Faire
            # channel — nothing was hidden by an error.
            unchanneled.append(str(user_id))
            continue
        orders = client.get_orders(from_iso, api_end, use_last_update=use_last_update)
        rows, n_missing = raw_order_rows(
            orders,
            user_id=str(user_id),
            inserted_at=run_ts,
        )
        all_rows.extend(rows)
        n_missing_total += n_missing

    if unchanneled:
        logger.warning(
            "%s of %s brand(s) in this group have no Faire Shipbob channel and were "
            "skipped: %s. Expected for brands on the list that never went live; "
            "investigate any that used to return orders.",
            len(unchanneled),
            len(user_ids),
            unchanneled,
        )

    if n_missing_total:
        raise RuntimeError(
            f"{n_missing_total} order(s) from GET /2025-07/order arrived without an "
            "order_id — failing rather than silently dropping them. ORDER_ID is half "
            "the upsert key. Investigate before rerunning."
        )
    if not all_rows:
        raise AirflowSkipException(
            f"No orders found for {from_iso}..{to_iso} in this brand group."
        )
    return pd.DataFrame(all_rows)


def build_order_ingest_tasks(*, window_kwargs: dict) -> None:
    """Wire the full fetch -> raw -> typed -> check chain into the active DAG.

    `window_kwargs` supplies the templated start/end that `resolve_window` falls back
    to when neither dag_run.conf nor DAG params set one.
    """
    resolve_brands = PythonOperator(  # noqa: AIR001
        task_id="resolve_brand_groups",
        python_callable=resolve_brand_groups,
        # Wall clock, not `{{ ts }}`: _INSERTED_AT records when the row was written to
        # Snowflake. On a catchup run `{{ ts }}` is the logical date, so backfilled
        # rows would claim to have been inserted on the date they cover.
        op_kwargs={"run_ts": RUN_TS_TEMPLATE, **window_kwargs},
    )

    load_raw_orders = SnowflakeUpsertTableFromPandasDataFrameOperator.partial(
        task_id="load_raw_orders",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_raw_orders",
        create_sql="sql/create_raw_orders.sql",
        # Both columns are non-null by construction: load_raw_order_group fails the
        # task on any order missing an id, and user_id comes from the group itself.
        # Never add a nullable column here. Under the operator's default
        # match_nulls=False the merge compares with `=`, not equal_null, so a null key
        # never matches an existing row: it takes WHEN NOT MATCHED and inserts a fresh
        # copy on every run, forever.
        id_cols=["user_id", "order_id"],
        df_callable=load_raw_order_group,
    ).expand(
        df_callable_kwargs=resolve_brands.output,
    )

    contract_raw_orders = SnowflakeTableContractOperator(
        task_id="contract_raw_orders",
        contract_file_location=CONTRACT_DIR / "raw_orders_contract.yaml",
        # Must wait for every brand group, not just the first. The three typed rebuilds
        # each read SHIPBOB_RAW_ORDERS at their own snapshot time, so if they start while
        # groups are still merging, SHIPMENTS and SHIPMENT_LINE_ITEMS can be built from
        # different vintages of raw and the line_items__shipment_id_exists check fails.
        # ONE_SUCCESS fired on the first finished group and did exactly that.
        #
        # NONE_FAILED_MIN_ONE_SUCCESS, not ALL_DONE: ALL_DONE fires even when every group
        # failed, skipped, or was removed, rebuilding from a table this run never wrote
        # and reporting green. A failed group now blocks the rebuild, so the typed layers
        # keep yesterday's vintage instead of being rebuilt from a half-written raw.
        trigger_rule=TriggerRule.NONE_FAILED_MIN_ONE_SUCCESS,
    )

    rebuild_orders = SnowflakeRebuildTableOperator(
        task_id="rebuild_orders",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_orders",
        create_sql="sql/create_orders.sql",
        sql=_from_raw_sql("rebuild_orders_from_raw.sql"),
        primary_key=["user_id", "order_id"],
    )

    contract_orders = SnowflakeTableContractOperator(
        task_id="contract_orders",
        contract_file_location=CONTRACT_DIR / "orders_contract.yaml",
    )

    rebuild_shipments = SnowflakeRebuildTableOperator(
        task_id="rebuild_shipments",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_shipments",
        create_sql="sql/create_shipments.sql",
        sql=_from_raw_sql("rebuild_shipments_from_raw.sql"),
        primary_key=["shipment_id"],
    )

    contract_shipments = SnowflakeTableContractOperator(
        task_id="contract_shipments",
        contract_file_location=CONTRACT_DIR / "shipments_contract.yaml",
    )

    rebuild_shipment_line_items = SnowflakeRebuildTableOperator(
        task_id="rebuild_shipment_line_items",
        schema_name=SHIPBOB_SCHEMA,
        table_name="shipbob_shipment_line_items",
        create_sql="sql/create_shipment_line_items.sql",
        sql=_from_raw_sql("rebuild_shipment_line_items_from_raw.sql"),
        primary_key=["shipment_id", "product_id"],
    )

    contract_shipment_line_items = SnowflakeTableContractOperator(
        task_id="contract_shipment_line_items",
        contract_file_location=CONTRACT_DIR / "shipment_line_items_contract.yaml",
    )

    all_brand_groups_loaded = EmptyOperator(
        task_id="all_brand_groups_loaded",
        # A leaf, and leaves are what Airflow evaluates for the dag run's state.
        # Ties the run state directly to the fetch, independent of how the rebuild
        # chain's trigger rules evolve: a failed brand group must never leave the run
        # green. NONE_FAILED, not ALL_SUCCESS: a group that skips because its brands
        # had no orders in the window is fine.
        trigger_rule=TriggerRule.NONE_FAILED,
    )

    check_line_items_have_shipments = SnowflakeSQLCheckOperator(
        task_id="line_items__shipment_id_exists",
        sql=_from_raw_sql("checks/line_items__shipment_id_exists.sql"),
    )

    check_shipments_have_orders = SnowflakeSQLCheckOperator(
        task_id="shipments__order_id_exists",
        sql=_from_raw_sql("checks/shipments__order_id_exists.sql"),
    )

    resolve_brands >> load_raw_orders >> contract_raw_orders
    load_raw_orders >> all_brand_groups_loaded
    contract_raw_orders >> rebuild_orders >> contract_orders
    contract_raw_orders >> rebuild_shipments >> contract_shipments
    contract_raw_orders >> rebuild_shipment_line_items >> contract_shipment_line_items

    [
        contract_shipments,
        contract_shipment_line_items,
    ] >> check_line_items_have_shipments
    [contract_orders, contract_shipments] >> check_shipments_have_orders
